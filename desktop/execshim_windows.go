//go:build windows

package main

import (
	"context"
	"os/exec"
)

type execCmd = exec.Cmd

func execCommandContext(ctx context.Context, name string, args ...string) *exec.Cmd {
	return exec.CommandContext(ctx, name, args...)
}
