import base64, json, os, struct, random
from argon2.low_level import hash_secret_raw, Type

def rotl(v,n): return ((v<<n)|(v>>(32-n))) & 0xffffffff
def qr(x,a,b,c,d):
    x[a]=(x[a]+x[b])&0xffffffff; x[d]=rotl(x[d]^x[a],16)
    x[c]=(x[c]+x[d])&0xffffffff; x[b]=rotl(x[b]^x[c],12)
    x[a]=(x[a]+x[b])&0xffffffff; x[d]=rotl(x[d]^x[a],8)
    x[c]=(x[c]+x[d])&0xffffffff; x[b]=rotl(x[b]^x[c],7)
def rounds(x):
    for _ in range(10):
        qr(x,0,4,8,12); qr(x,1,5,9,13); qr(x,2,6,10,14); qr(x,3,7,11,15)
        qr(x,0,5,10,15); qr(x,1,6,11,12); qr(x,2,7,8,13); qr(x,3,4,9,14)
def block(kw, c, n3):
    st=[0x61707865,0x3320646e,0x79622d32,0x6b206574]+list(kw)+[c]+list(n3)
    x=st[:]; rounds(x)
    return struct.pack('<16I', *[(x[i]+st[i])&0xffffffff for i in range(16)])
def hchacha(key, n16):
    st=[0x61707865,0x3320646e,0x79622d32,0x6b206574]+list(struct.unpack('<8I',key))+list(struct.unpack('<4I',n16))
    x=st[:]; rounds(x)
    return struct.pack('<8I', x[0],x[1],x[2],x[3],x[12],x[13],x[14],x[15])
def poly1305(key, msg):
    r=int.from_bytes(key[:16],'little') & 0x0ffffffc0ffffffc0ffffffc0fffffff
    s=int.from_bytes(key[16:32],'little'); p=(1<<130)-5
    acc=0; i=0; uno=bytes([1])
    while i<len(msg):
        acc=((acc+int.from_bytes(msg[i:i+16]+uno,'little'))*r)%p
        i+=16
    return ((acc+s)%(1<<128)).to_bytes(16,'little')

def push(plano, key, header, tag=3):
    k=hchacha(key, header[:16])
    kw=struct.unpack('<8I',k)
    n3=(1, struct.unpack('<I',header[16:20])[0], struct.unpack('<I',header[20:24])[0])
    polykey=block(kw,0,n3)[:32]
    ks1=block(kw,1,n3)
    buf=bytearray(64); buf[0]=tag
    for i in range(64): buf[i]^=ks1[i]
    primer=bytes([buf[0]])
    cuerpo=bytearray(); c=2; i=0
    while i<len(plano):
        ks=block(kw,c,n3)
        for j in range(min(64,len(plano)-i)): cuerpo.append(plano[i+j]^ks[j])
        i+=64; c+=1
    cuerpo=bytes(cuerpo)
    mlen=len(cuerpo)
    relleno=mlen%16
    datos=bytes(buf)+cuerpo+bytes(relleno)+struct.pack('<Q',0)+struct.pack('<Q',64+mlen)
    return primer+cuerpo+poly1305(polykey,datos)

def pull(ct, key, header):
    k=hchacha(key, header[:16])
    kw=struct.unpack('<8I',k)
    n3=(1, struct.unpack('<I',header[16:20])[0], struct.unpack('<I',header[20:24])[0])
    polykey=block(kw,0,n3)[:32]
    ks1=block(kw,1,n3)
    buf=bytearray(64); buf[0]=ct[0]
    for i in range(64): buf[i]^=ks1[i]
    tag=buf[0]; buf[0]=ct[0]
    mlen=len(ct)-17
    cuerpo=ct[1:1+mlen]; mac=ct[1+mlen:]
    relleno=mlen%16
    datos=bytes(buf)+cuerpo+bytes(relleno)+struct.pack('<Q',0)+struct.pack('<Q',64+mlen)
    if poly1305(polykey,datos)!=mac: raise ValueError('mac no cuadra')
    out=bytearray(); c=2; i=0
    while i<mlen:
        ks=block(kw,c,n3)
        for j in range(min(64,mlen-i)): out.append(cuerpo[i+j]^ks[j])
        i+=64; c+=1
    return tag, bytes(out)

codigos = [
 ("GitHub","toby@example.com","JBSWY3DPEHPK3PXP","SHA1",6,30),
 ("GitLab","toby@example.com","KRSXG5CTMVRXEZLU","SHA1",6,30),
 ("Google","toby@gmail.example","MFRGGZDFMZTWQ2LK","SHA1",6,30),
 ("AWS produccion","toby-admin","GEZDGNBVGY3TQOJQ","SHA1",6,30),
 ("Cloudflare","toby@example.com","ONSWG4TFOQ======","SHA1",6,30),
 ("Vercel","toby@example.com","NB2HI4B2F4XWK6DBNVYGYZJTOV4WIZLT","SHA256",8,60),
 ("Linear","toby@example.com","JBSWY3DPEHPK3PXP2","SHA1",6,30),
 ("Notion","toby@example.com","KRSXG5CTMVRXEZLV","SHA1",6,30),
 ("Slack","toby@example.com","MFRGGZDFMZTWQ2LM","SHA1",6,30),
 ("Figma","toby@example.com","GEZDGNBVGY3TQOJR","SHA1",6,30),
 ("Stripe","toby@example.com","ONSWG4TFOQAAAAA","SHA1",6,30),
 ("Banco","toby.banco","JBSWY3DPEHPK3PXP3","SHA1",6,30),
 ("Correo","toby@hotmail.example","KRSXG5CTMVRXEZLW","SHA1",6,30),
 ("Dropbox","toby@example.com","MFRGGZDFMZTWQ2LN","SHA1",6,30),
 ("Reddit","toby@example.com","GEZDGNBVGY3TQOJS","SHA1",6,30),
 ("Steam","toby@example.com","ONSWG4TFOQBBBBB","SHA1",6,30),
 ("Twitch","toby@example.com","JBSWY3DPEHPK3PXP4","SHA1",6,30),
 ("Hosting","root@servidor","KRSXG5CTMVRXEZLX","SHA1",6,30),
 ("VPN","toby","MFRGGZDFMZTWQ2LP","SHA1",6,30),
 ("Router","admin","GEZDGNBVGY3TQOJT","SHA1",6,30),
 ("Trabajo","toby@empresa.example","ONSWG4TFOQCCCCC","SHA1",6,30),
 ("Viejo foro","toby","JBSWY3DPEHPK3PXP5","SHA1",6,30),
]
lineas=[]
for emisor, cuenta, secreto, alg, dig, per in codigos:
    lineas.append("otpauth://totp/%s:%s?secret=%s&issuer=%s&algorithm=%s&digits=%d&period=%d"
                  % (emisor.replace(' ','%20'), cuenta.replace('@','%40'), secreto, emisor.replace(' ','%20'), alg, dig, per))
texto = "\n".join(lineas) + "\n"
os.makedirs("ci", exist_ok=True)
open("ci/ente-codigos.txt","w").write(texto)
print("codigos:", len(lineas), "bytes:", len(texto))

# El cifrado, como lo hace Ente: Argon2id + secretstream en un solo trozo.
contrasena = "ClaveEnte2026"
salt = bytes(random.getrandbits(8) for _ in range(16))
mem_limit = 64 * 1024 * 1024
ops_limit = 3
clave = hash_secret_raw(secret=contrasena.encode(), salt=salt, time_cost=ops_limit,
                        memory_cost=mem_limit // 1024, parallelism=1, hash_len=32, type=Type.ID)
cabecera = bytes(random.getrandbits(8) for _ in range(24))
cifrado = push(texto.encode(), clave, cabecera)
salida = {
    "version": 1,
    "kdfParams": {"memLimit": mem_limit, "opsLimit": ops_limit,
                  "salt": base64.b64encode(salt).decode()},
    "encryptedData": base64.b64encode(cifrado).decode(),
    "encryptionNonce": base64.b64encode(cabecera).decode(),
}
open("ci/ente-cifrado.json","w").write(json.dumps(salida, indent=1))

# Comprobacion: el mismo camino que hara la app.
tag, plano = pull(base64.b64decode(salida["encryptedData"]), clave, base64.b64decode(salida["encryptionNonce"]))
assert plano.decode() == texto, "no cuadra el descifrado de prueba"
print("cifrado ok, tag", tag, "contrasena:", contrasena)
print("json bytes:", os.path.getsize("ci/ente-cifrado.json"))
