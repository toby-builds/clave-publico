import base64, html, sys

def uuid(n):
    return base64.b64encode(n.to_bytes(16, 'big')).decode()

def otp_uri(issuer, user, secret="JBSWY3DPEHPK3PXP"):
    return ("otpauth://totp/%s:%s?secret=%s&issuer=%s&algorithm=SHA1&digits=6&period=30"
            % (issuer, user, secret, issuer))

personal = [
    ("Netflix", "toby@example.invalid", "Clave-Netflix-2026!", "https://www.netflix.com",
     "Cuenta de mentira para ver la app", otp_uri("Netflix", "toby@example.invalid")),
    ("Google", "toby.maiz@example.invalid", "Clave-Google-2026!", "https://accounts.google.com", "", None),
    ("Amazon", "toby@example.invalid", "Clave-Amazon-2026!", "https://www.amazon.com", "", None),
    ("GitHub", "toby-builds", "Clave-GitHub-2026!", "https://github.com", "",
     otp_uri("GitHub", "toby-builds")),
    ("Spotify", "toby@example.invalid", "Clave-Spotify-2026!", "https://www.spotify.com", "", None),
    ("Facebook", "toby@example.invalid", "Clave-Facebook-2026!", "https://www.facebook.com", "", None),
    ("Instagram", "toby@example.invalid", "Clave-Instagram-2026!", "https://www.instagram.com", "", None),
    ("Proton", "toby@example.invalid", "Clave-Proton-2026!", "https://account.proton.me", "", None),
    ("Steam", "toby_maiz", "Clave-Steam-2026!", "https://store.steampowered.com", "", None),
    ("PayPal", "toby@example.invalid", "Clave-PayPal-2026!", "https://www.paypal.com", "", None),
    ("X", "tobymaiz", "Clave-X-2026!", "https://x.com", "", None),
    ("Dropbox", "toby@example.invalid", "Clave-Dropbox-2026!", "https://www.dropbox.com", "", None),
]
trabajo = [
    ("Correo del trabajo", "toby@trabajo.example", "Clave-Trabajo-2026!", "https://mail.trabajo.example", "", None),
    ("Servidor SSH", "root", "Clave-Servidor-2026!", "", "Servidor de casa. Datos de mentira.", None),
]

counter = [100]

def entry(title, user, pwd, url, notes="", otp=None):
    counter[0] += 1
    fields = [("Title", title), ("UserName", user), ("Password", pwd)]
    if url:
        fields.append(("URL", url))
    if notes:
        fields.append(("Notes", notes))
    if otp:
        fields.append(("otp", otp))
    body = "".join("\t\t\t\t\t<String><Key>%s</Key><Value>%s</Value></String>\n" % (k, html.escape(v))
                   for k, v in fields)
    return "\t\t\t<Entry>\n\t\t\t\t<UUID>%s</UUID>\n%s\t\t\t</Entry>\n" % (uuid(counter[0]), body)

def group(gid, name, rows):
    body = "".join(entry(*r) for r in rows)
    return "\t\t<Group>\n\t\t\t<UUID>%s</UUID>\n\t\t\t<Name>%s</Name>\n%s\t\t</Group>\n" % (uuid(gid), name, body)

xml = (
    '<?xml version="1.0" encoding="utf-8" standalone="yes"?>\n'
    "<KeePassFile>\n\t<Meta>\n\t\t<Generator>KeePass</Generator>\n"
    "\t\t<DatabaseName>Demo Clave</DatabaseName>\n"
    "\t\t<DatabaseDescription>Datos ficticios para la copia de prueba. Nada de aqui es real.</DatabaseDescription>\n"
    "\t</Meta>\n\t<Root>\n"
    + group(1, "Personal", personal)
    + group(2, "Trabajo", trabajo)
    + "\t</Root>\n</KeePassFile>\n"
)

out = sys.argv[1]
with open(out, "w") as f:
    f.write(xml)
print("escrito", out, len(xml), "bytes")
