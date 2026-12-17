from PIL import Image, ImageDraw
import math

def _caps(d, pts, color, w):
    r=w/2
    for (x,y) in pts:
        d.ellipse([x-r,y-r,x+r,y+r], fill=color)

def linea(d, pts, color, w=7):
    d.line(pts, fill=color, width=w, joint="curve")
    _caps(d, pts, color, w)

def circulo(d, cx, cy, r, color, w=7):
    d.ellipse([cx-r,cy-r,cx+r,cy+r], outline=color, width=w)

def rect_redondo(d, x0,y0,x1,y1, radio, color, w=7):
    d.rounded_rectangle([x0,y0,x1,y1], radius=radio, outline=color, width=w)

def icono(nombre, color, lado=104):
    img=Image.new("RGBA",(lado,lado),(0,0,0,0))
    d=ImageDraw.Draw(img)
    w=8
    if nombre=="debil":
        # una llave de trazo simple, como las de Proton
        circulo(d, 36, 36, 19, color, w)
        linea(d, [(49,49),(80,80)], color, w)
        linea(d, [(66,66),(60,74)], color, w)
        linea(d, [(75,75),(69,83)], color, w)
    elif nombre=="repetida":
        rect_redondo(d, 20,20,64,64, 12, color, w)
        rect_redondo(d, 40,40,84,84, 12, color, w)
    elif nombre=="dos":
        pts=[(52,18),(82,30),(82,54),(52,82),(22,54),(22,30),(52,18)]
        linea(d, pts, color, w)
        circulo(d, 52, 46, 9, color, w)
        linea(d, [(52,55),(52,64)], color, w)
    return img
