import sys
sys.path.insert(0,'/tmp/mock')
from glifos import glifo
from trazo import icono as icono_trazo
from PIL import Image, ImageDraw, ImageFont

W,H=1080,2400
BG="#191927"; SURF="#1F1F31"; BORDER="#2C2C42"; TXT="#FFFFFF"; TXT2="#9A9AB3"
ACC="#6D4AFF"; ACCS="#A779FF"; BOX="#2A2A42"; VERDE="#3ED598"; PEL="#F08FA4"

def f(size, bold=False, medium=False):
    p = "/usr/share/fonts/truetype/noto/NotoSans-%s.ttf" % ("Bold" if bold else ("Medium" if medium else "Regular"))
    return ImageFont.truetype(p, size)

img=Image.new("RGB",(W,H),BG); d=ImageDraw.Draw(img)

def card(x,y,w,h,r=24,fill=SURF,outline=None):
    d.rounded_rectangle([x,y,x+w,y+h], radius=r, fill=fill, outline=outline, width=2)

def chevron(cx,cy,col=TXT2,s=10):
    d.line([(cx-s/2,cy-s/2),(cx+s/2,cy),(cx-s/2,cy+s/2)],fill=col,width=3,joint="curve")

# ---- cabecera ----
card(48,72,96,96,r=48,fill=SURF)
d.line([(112,104),(96,120),(112,136)],fill=TXT,width=4,joint="curve")
d.text((168,84),"Seguridad",font=f(84,True),fill=TXT)

# ---- resumen ----
y=232
card(48,y,W-96,3*156+24)
filas=[("Contraseñas débiles","11","#FFA07A","debil"),
       ("Contraseñas repetidas","5","#B79BFF","repetida"),
       ("Inicios de sesión sin 2FA","38","#6FD3B0","dos")]
for i,(lab,num,col,nombre_icono) in enumerate(filas):
    ry=y+12+i*156
    card(72,ry+16,96,96,r=24,fill=BOX)
    ic=icono_trazo(nombre_icono, col)
    img.paste(ic,(72+(96-ic.width)//2, ry+16+(96-ic.height)//2), ic)
    d.text((196,ry+34),lab,font=f(46,False),fill=TXT)
    d.text((196,ry+96),"Toca para ver la lista",font=f(36),fill=TXT2)
    tw=d.textlength(num,font=f(52,True))
    d.text((W-96-56-tw,ry+62),num,font=f(52,True),fill=TXT)
    chevron(W-96-24,ry+64)
    if i<2: d.line([(72,ry+148),(W-72,ry+148)],fill=BORDER,width=2)

# ---- lista de ejemplo con los logos reales de sus sitios ----
y2=y+3*156+24+44
d.text((48,y2),"Contraseñas débiles",font=f(44,True),fill=TXT)
y2+=72
FILAS=[("reddit.com","cesarronier@protonmail.com","reddit_com.img",None),
       ("facebook.com","cesarronier@protonmail.com","facebook_com.img",None),
       ("cloudflare.com","cesarronier@protonmail.com","cloudflare_com.img",None),
       ("proton.me","cesarronier","proton_me.img",None),
       ("bold.co","cesarronier@protonmail.com","bold_co.img",None),
       ("maíz","nxkxxnx",None,"#2F7D6B")]
ALTO=140
card(48,y2,W-96,len(FILAS)*ALTO+24)
for i,(tit,sub,logo,col) in enumerate(FILAS):
    ry=y2+12+i*ALTO
    cx,cy=72+44, ry+ALTO//2
    if logo:
        # como la app: el logo dentro del azulejo redondeado
        d.rounded_rectangle([72,ry+ (ALTO-88)//2, 72+88, ry+(ALTO-88)//2+88], radius=22, fill=BOX)
        im=Image.open('/tmp/mock/logos/'+logo).convert("RGBA")
        lado=64
        im=im.resize((lado,lado), Image.LANCZOS)
        img.paste(im,(72+(88-lado)//2, ry+(ALTO-88)//2+(88-lado)//2), im)
    else:
        d.ellipse([72,ry+(ALTO-88)//2, 72+88, ry+(ALTO-88)//2+88], fill=col)
        d.text((72+44, ry+ALTO//2), "M", font=f(46,True), fill="#FFFFFF", anchor="mm")
    d.text((196,ry+38),tit,font=f(44),fill=TXT)
    d.text((196,ry+92),sub,font=f(34),fill=TXT2)
    chevron(W-96-24,ry+ALTO//2)
    if i<len(FILAS)-1: d.line([(196,ry+ALTO-2),(W-72,ry+ALTO-2)],fill=BORDER,width=2)

# ---- importar y configuracion ----
y3=y2+len(FILAS)*140+24+44
d.text((48,y3),"Ajustes",font=f(44,True),fill=TXT)
y3+=72
card(48,y3,W-96,2*176+24)
ajustes=[("Importar contraseñas y códigos","Proton, Ente, Enpass o KeePass","ic_file_key_white_24dp"),
         ("Configuración","Tema, seguridad, autorrelleno","ic_settings_white_24dp")]
for i,(lab,sub,nombre_icono) in enumerate(ajustes):
    ry=y3+12+i*176
    card(72,ry+20,96,96,r=24,fill=BOX)
    ic=glifo(nombre_icono, 104, (167,121,255))
    img.paste(ic,(72+(96-ic.width)//2, ry+20+(96-ic.height)//2), ic)
    d.text((196,ry+40),lab,font=f(44),fill=ACCS)
    d.text((196,ry+104),sub,font=f(34),fill=TXT2)
    chevron(W-96-24,ry+68)
    if i<1: d.line([(72,ry+168),(W-72,ry+168)],fill=BORDER,width=2)

# ---- barra de abajo ----
bar=H-180
d.line([(0,bar),(W,bar)],fill=BORDER,width=2)
xs=[108,324,540,756,972]
# lista
d.line([(xs[0]-22,bar+62),(xs[0]+22,bar+62)],fill=TXT,width=5)
d.line([(xs[0]-22,bar+78),(xs[0]+22,bar+78)],fill=TXT,width=5)
d.line([(xs[0]-22,bar+94),(xs[0]+14,bar+94)],fill=TXT,width=5)
# escudo activo
d.polygon([(xs[1],bar+50),(xs[1]+24,bar+62),(xs[1]+24,bar+84),(xs[1],bar+102),(xs[1]-24,bar+84),(xs[1]-24,bar+62)],fill=ACC)
# mas
d.line([(xs[2]-20,bar+76),(xs[2]+20,bar+76)],fill=TXT,width=5)
d.line([(xs[2],bar+56),(xs[2],bar+96)],fill=TXT,width=5)
# rejilla
for dx in (-18,4):
    for dy in (58,80):
        d.rectangle([xs[3]+dx,bar+dy,xs[3]+dx+14,bar+dy+14],outline=TXT,width=4)
# persona
d.ellipse([xs[4]-14,bar+52,xs[4]+14,bar+80],outline=TXT,width=4)
d.arc([xs[4]-24,bar+78,xs[4]+24,bar+112],start=180,end=360,fill=TXT,width=4)

img.save("/downloads/seguridad-propuesta.png")
print("ok", img.size)
