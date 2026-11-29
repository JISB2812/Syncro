from PIL import Image, ImageDraw
import math
S=2048
def logo(bg=True, pad=0.0):
    c=S/2; r=S*0.2*(1-pad); w=int(S*0.075*(1-pad)); off=S*0.11*(1-pad)
    A=Image.new("RGBA",(S,S),(0,0,0,0)); ImageDraw.Draw(A).ellipse([c-off-r,c-r,c-off+r,c+r],outline=(34,211,238,255),width=w)
    B=Image.new("RGBA",(S,S),(0,0,0,0)); ImageDraw.Draw(B).ellipse([c+off-r,c-r,c+off+r,c+r],outline=(167,139,250,255),width=w)
    im=Image.new("RGBA",(S,S),(0,0,0,0))
    if bg: ImageDraw.Draw(im).rounded_rectangle([0,0,S-1,S-1],radius=int(S*0.23),fill=(14,16,32,255))
    im=Image.alpha_composite(im,A); im=Image.alpha_composite(im,B)
    rr=r-w/2; iy=c-math.sqrt(rr*rr-off*off)
    m=Image.new("L",(S,S),0); ImageDraw.Draw(m).rectangle([0,0,S,int(c)],fill=255)
    top=Image.new("RGBA",(S,S),(0,0,0,0)); top.paste(A,(0,0),m)
    return Image.alpha_composite(im,top)
full=logo().resize((1024,1024),Image.LANCZOS); full.save("logo.png")
full.save("../desktop/icon.ico",sizes=[(16,16),(24,24),(32,32),(48,48),(64,64),(128,128),(256,256)])
logo(bg=False,pad=0.3).resize((432,432),Image.LANCZOS).save("fg.png")
full.resize((192,192),Image.LANCZOS).save("legacy.png")
