// Baut aus Turgays Augen-Bildern die App-Icons: Hintergrund #14112B, Bild + Schriftzug mittig in der sicheren Zone.
const { chromium } = require('playwright'); const fs=require('fs');
const U=fs.readFileSync('uhr.b64','utf8'), H=fs.readFileSync('handy.b64','utf8');
const HG='#14112B';
const txt=`<tspan fill="#9C7BDB">Epi</tspan><tspan fill="#E6E1F2">Eye</tspan>`;
const rund=`<svg width="100%" height="100%" viewBox="0 0 512 512"><defs><path id="bogen" d="M 40,256 A 216,216 0 0,0 472,256"/></defs>
 <image href="data:image/png;base64,${U}" width="512" height="512"/>
 <text font-family="Roboto, Segoe UI, Arial, sans-serif" font-weight="700" font-size="50" letter-spacing="2"><textPath href="#bogen" startOffset="50%" text-anchor="middle" dominant-baseline="middle">${txt}</textPath></text></svg>`;
const eckig=`<svg width="100%" height="100%" viewBox="0 0 512 512">
 <image href="data:image/png;base64,${H}" width="512" height="512"/>
 <text x="256" y="446" text-anchor="middle" dominant-baseline="central" font-family="Roboto, Segoe UI, Arial, sans-serif" font-weight="700" font-size="56" letter-spacing="2">${txt}</text></svg>`;
// weicher Rand, damit kein Ring zum Hintergrund sichtbar ist
const blende = (inhalt, d, form) => `<div style="width:${d}px;height:${d}px;-webkit-mask-image:${form==='rund'
  ? 'radial-gradient(circle, #000 64%, transparent 71%)'
  : 'radial-gradient(ellipse 72% 72% at 50% 50%, #000 80%, transparent 100%)'}">${inhalt}</div>`;
const seite = (g, inhalt, d, form, hg=true) => `<html><body style="margin:0"><div style="width:${g}px;height:${g}px;background:${hg?HG:'transparent'};display:flex;align-items:center;justify-content:center">${blende(inhalt,d,form)}</div></body></html>`;
(async()=>{ const b=await chromium.launch(); const p=await b.newPage();
 async function bild(datei,g,inhalt,anteil,form,rundAussen){
   await p.setViewportSize({width:g,height:g});
   let html=seite(g,inhalt,Math.round(g*anteil),form);
   if (rundAussen) html=html.replace('display:flex','display:flex;border-radius:50%');
   if (rundAussen==='eckig') html=html.replace('border-radius:50%','border-radius:22%');
   await p.setContent(html); await p.screenshot({path:datei, omitBackground:true}); }
 fs.mkdirSync('bild',{recursive:true});
 // Vordergrund der adaptiven Icons (432 px = 108 dp in xxxhdpi); sichtbar sind die inneren 72 dp
 await bild('bild/uhr_vorne.png',432,rund,0.66,'rund');
 await bild('bild/handy_vorne.png',432,eckig,0.66,'eckig');
 // Alte Icon-Dateien (nur Android < 8, der Vollständigkeit halber): ganze Fläche
 for (const [d,g] of [['mdpi',48],['hdpi',72],['xhdpi',96],['xxhdpi',144],['xxxhdpi',192]]) {
   fs.mkdirSync('bild/mipmap-'+d,{recursive:true});
   await bild(`bild/mipmap-${d}/uhr_ic_launcher.png`,g,rund,0.98,'rund','eckig');
   await bild(`bild/mipmap-${d}/uhr_ic_launcher_round.png`,g,rund,0.98,'rund',true);
   await bild(`bild/mipmap-${d}/handy_ic_launcher.png`,g,eckig,0.98,'eckig','eckig');
   await bild(`bild/mipmap-${d}/handy_ic_launcher_round.png`,g,eckig,0.98,'eckig',true);
 }
 // Logo fürs README
 await p.setViewportSize({width:512,height:512});
 await p.setContent(`<html><body style="margin:0;background:transparent"><div style="width:512px;height:512px;border-radius:50%;overflow:hidden;background:${HG}">${rund}</div></body></html>`);
 await p.screenshot({path:'bild/logo.png', omitBackground:true});
 // Vorschau, wie Android maskiert (Kreis = Uhr/viele Handys, abgerundet = Samsung)
 await p.setViewportSize({width:760,height:300});
 const u=fs.readFileSync('bild/uhr_vorne.png').toString('base64'), h=fs.readFileSync('bild/handy_vorne.png').toString('base64');
 const m=(b64,r,g)=>`<div style="width:${g}px;height:${g}px;border-radius:${r};overflow:hidden;background:${HG}"><img src="data:image/png;base64,${b64}" style="width:${g*1.5}px;height:${g*1.5}px;margin:-${g*0.25}px"></div>`;
 await p.setContent(`<html><body style="margin:0;background:#2b2b2b;color:#ccc;font-family:sans-serif"><div style="display:flex;gap:26px;padding:20px;align-items:end">
  <div style="text-align:center">${m(u,'50%',220)}<br>Uhr</div><div style="text-align:center">${m(h,'50%',150)}<br>Handy rund</div>
  <div style="text-align:center">${m(h,'28%',150)}<br>Handy Samsung</div><div style="text-align:center">${m(u,'50%',56)}<br>klein</div><div style="text-align:center">${m(h,'28%',56)}<br>klein</div></div></body></html>`);
 await p.screenshot({path:'vorschau3.png'});
 await b.close();})();
