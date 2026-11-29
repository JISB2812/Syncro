package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/hex"
	"encoding/pem"
	"math/big"
	"os"
	"path/filepath"
	"time"
)

// Identity: certificado autofirmado ECDSA P-256 propio del equipo.
type Identity struct {
	ID   string
	Cert tls.Certificate
	FP   string // SHA-256 hex del certificado DER
}

func fingerprint(der []byte) string {
	h := sha256.Sum256(der)
	return hex.EncodeToString(h[:])
}

func loadOrCreateIdentity(dir string) (*Identity, error) {
	certPath := filepath.Join(dir, "cert.pem")
	keyPath := filepath.Join(dir, "key.pem")
	idPath := filepath.Join(dir, "id")
	if _, err := os.Stat(certPath); err != nil {
		key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
		if err != nil {
			return nil, err
		}
		serial, _ := rand.Int(rand.Reader, big.NewInt(1<<62))
		tpl := &x509.Certificate{
			SerialNumber: serial,
			Subject:      pkix.Name{CommonName: "syncro"},
			NotBefore:    time.Now().Add(-24 * time.Hour),
			NotAfter:     time.Now().AddDate(30, 0, 0),
			KeyUsage:     x509.KeyUsageDigitalSignature,
			ExtKeyUsage:  []x509.ExtKeyUsage{x509.ExtKeyUsageServerAuth, x509.ExtKeyUsageClientAuth},
		}
		der, err := x509.CreateCertificate(rand.Reader, tpl, tpl, &key.PublicKey, key)
		if err != nil {
			return nil, err
		}
		kb, _ := x509.MarshalECPrivateKey(key)
		os.WriteFile(certPath, pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der}), 0600)
		os.WriteFile(keyPath, pem.EncodeToMemory(&pem.Block{Type: "EC PRIVATE KEY", Bytes: kb}), 0600)
		os.WriteFile(idPath, []byte(randomID()), 0600)
	}
	cert, err := tls.LoadX509KeyPair(certPath, keyPath)
	if err != nil {
		return nil, err
	}
	idb, _ := os.ReadFile(idPath)
	id := string(idb)
	if id == "" {
		id = randomID()
		os.WriteFile(idPath, []byte(id), 0600)
	}
	return &Identity{ID: id, Cert: cert, FP: fingerprint(cert.Certificate[0])}, nil
}

func randomID() string {
	b := make([]byte, 8)
	rand.Read(b)
	return hex.EncodeToString(b)
}

func randomToken() string {
	b := make([]byte, 12)
	rand.Read(b)
	return hex.EncodeToString(b)
}

// La verificación real se hace por huella tras el handshake (pinning).
func (id *Identity) serverTLS() *tls.Config {
	return &tls.Config{
		Certificates: []tls.Certificate{id.Cert},
		ClientAuth:   tls.RequireAnyClientCert,
		MinVersion:   tls.VersionTLS12,
	}
}

func (id *Identity) clientTLS() *tls.Config {
	return &tls.Config{
		Certificates:       []tls.Certificate{id.Cert},
		InsecureSkipVerify: true,
		MinVersion:         tls.VersionTLS12,
	}
}

// Código corto de verificación (SAS) a partir de ambas huellas.
func sasCode(fpA, fpB string) string {
	a, b := fpA, fpB
	if a > b {
		a, b = b, a
	}
	h := sha256.Sum256([]byte(a + b))
	n := (uint32(h[0])<<16 | uint32(h[1])<<8 | uint32(h[2])) % 1000000
	return leftPad(n)
}

func leftPad(n uint32) string {
	s := []byte("000000")
	for i := 5; i >= 0; i-- {
		s[i] = byte('0' + n%10)
		n /= 10
	}
	return string(s)
}
