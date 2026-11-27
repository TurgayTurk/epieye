# Ein Auge, in der Iris eine EKG-Zacke (R-Zacke). Koordinaten im 108er-Raster (adaptives Icon, sichere Zone r=33).
HG = '#14102B'        # Hintergrund: sehr dunkles Violett
AUGE = '#FFFFFF'
IRIS = '#7E57C2'      # Lila – Farbe der Epilepsie-Aufmerksamkeit (Purple Day)
IRIS_RAND = '#B39DDB'
PULS = '#FFFFFF'
# Auge (Mandelform)
AUGE_PFAD = 'M20,54 Q54,20 88,54 Q54,88 20,54 Z'
# Iris als Kreis (r=15) – in VectorDrawable als zwei Bögen
def kreis(cx, cy, r):
    return f'M{cx-r},{cy} A{r},{r} 0 1,1 {cx+r},{cy} A{r},{r} 0 1,1 {cx-r},{cy} Z'
IRIS_PFAD = kreis(54, 54, 15)
# EKG: Grundlinie – P-Welle – Q – R-Zacke (hoch, über die Iris hinaus) – S – T-Welle – Grundlinie
GLANZ = kreis(46.5, 47.5, 2.6)
# Wimpern: kurze Striche am oberen Lid, nach außen gerichtet
def _wimpern(laenge=7.5):
    import math
    p0, c, p2 = (20, 54), (54, 20), (88, 54)
    teile = []
    for t in (0.2, 0.35, 0.5, 0.65, 0.8):
        x = (1-t)**2*p0[0] + 2*t*(1-t)*c[0] + t*t*p2[0]
        y = (1-t)**2*p0[1] + 2*t*(1-t)*c[1] + t*t*p2[1]
        dx = 2*(1-t)*(c[0]-p0[0]) + 2*t*(p2[0]-c[0])
        dy = 2*(1-t)*(c[1]-p0[1]) + 2*t*(p2[1]-c[1])
        n = math.hypot(dx, dy); nx, ny = dy/n, -dx/n          # Normale nach oben/außen
        if ny > 0: nx, ny = -nx, -ny
        x0, y0 = x + nx*2.5, y + ny*2.5                         # knapp über dem Lidstrich beginnen
        teile.append(f'M{x0:.2f},{y0:.2f} L{x0+nx*laenge:.2f},{y0+ny*laenge:.2f}')
    return ' '.join(teile)
WIMPERN = _wimpern()
EKG = 'M33,57 L41,57 Q43.5,53 46,57 L49,57 L51,60 L54,35 L57,68 L59.5,57 L62,57 Q65.5,51 69,57 L75,57'

def svg(groesse=512, rund=False, nur_vorne=False, mono=False):
    k = []
    if not nur_vorne:
        if rund: k.append(f'<circle cx="54" cy="54" r="54" fill="{HG}"/>')
        else: k.append(f'<rect width="108" height="108" rx="24" fill="{HG}"/>')
    f = '#FFFFFF' if mono else None
    k.append(f'<path d="{AUGE_PFAD}" fill="none" stroke="{f or AUGE}" stroke-width="4.5" stroke-linejoin="round"/>')
    k.append(f'<path d="{WIMPERN}" fill="none" stroke="{f or AUGE}" stroke-width="3.5" stroke-linecap="round"/>')
    if mono:
        k.append(f'<path d="{IRIS_PFAD}" fill="none" stroke="#FFFFFF" stroke-width="3"/>')
    else:
        k.append(f'<path d="{IRIS_PFAD}" fill="{IRIS}" stroke="{IRIS_RAND}" stroke-width="1.5"/>')
    if not mono: k.append(f'<path d="{GLANZ}" fill="#FFFFFF" fill-opacity="0.85"/>')
    k.append(f'<path d="{EKG}" fill="none" stroke="{f or PULS}" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>')
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{groesse}" height="{groesse}" viewBox="0 0 108 108">' + ''.join(k) + '</svg>'

def vector(mono=False, hintergrund=False):
    kopf = '<?xml version="1.0" encoding="utf-8"?>\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">\n'
    if hintergrund:
        return kopf + f'    <path android:fillColor="{HG}" android:pathData="M0,0h108v108h-108z"/>\n</vector>\n'
    w = '#FFFFFFFF'
    t = kopf + '    <!-- EpiEye: Auge, in der Iris eine EKG-Zacke (R-Zacke) -->\n'
    t += f'    <path android:pathData="{AUGE_PFAD}" android:strokeColor="{w if mono else AUGE}" android:strokeWidth="4.5" android:strokeLineJoin="round" android:fillColor="#00000000"/>\n'
    t += f'    <path android:pathData="{WIMPERN}" android:strokeColor="{w if mono else AUGE}" android:strokeWidth="3.5" android:strokeLineCap="round" android:fillColor="#00000000"/>\n'
    if mono:
        t += f'    <path android:pathData="{IRIS_PFAD}" android:strokeColor="{w}" android:strokeWidth="3" android:fillColor="#00000000"/>\n'
    else:
        t += f'    <path android:pathData="{IRIS_PFAD}" android:fillColor="{IRIS}" android:strokeColor="{IRIS_RAND}" android:strokeWidth="1.5"/>\n'
    if not mono:
        t += f'    <path android:pathData="{GLANZ}" android:fillColor="#FFFFFF" android:fillAlpha="0.85"/>\n'
    t += f'    <path android:pathData="{EKG}" android:strokeColor="{w if mono else PULS}" android:strokeWidth="3" android:strokeLineCap="round" android:strokeLineJoin="round" android:fillColor="#00000000"/>\n'
    return t + '</vector>\n'

def logo_mit_name(breite=640):
    innen = svg(rund=True).split('>', 1)[1].rsplit('</svg>', 1)[0]
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="{breite}" height="{breite*1.3:.0f}" viewBox="0 0 108 140">'
            + innen +
            f'<text x="54" y="131" text-anchor="middle" font-family="Segoe UI, Roboto, Helvetica, Arial, sans-serif" '
            f'font-size="22" font-weight="700" fill="{IRIS}">Epi<tspan fill="#8E8AA3">Eye</tspan></text></svg>')

if __name__ == '__main__':
    import os
    os.makedirs('aus', exist_ok=True)
    open('aus/logo.svg','w').write(logo_mit_name())
    open('aus/icon.svg','w').write(svg())
    open('aus/rund.svg','w').write(svg(rund=True))
    open('aus/mono.svg','w').write(svg(mono=True, nur_vorne=True))
    open('aus/ic_launcher_foreground.xml','w').write(vector())
    open('aus/ic_launcher_monochrome.xml','w').write(vector(mono=True))
    open('aus/ic_launcher_background.xml','w').write(vector(hintergrund=True))
