// Renders the Android launcher icons, notification icon and splash screens from icon/icon_cards.svg (variant A).
// Run: node scripts/make-icons.js   (uses Playwright's Chromium to rasterise SVG)
const {chromium} = require('playwright');
const fs = require('fs');
const path = require('path');
const root = path.resolve(__dirname, '..');
const res = path.join(root, 'android/app/src/main/res');
const full = fs.readFileSync(path.join(root, 'icon/icon_cards.svg'), 'utf8');
// artwork only (no background), centred on (520, 515) in the 1024 design
const art = full.replace(/<rect width="1024" height="1024"[^>]*\/>/, '').replace(/<circle[^>]*\/>/, '').replace(/^[\s\S]*?<svg[^>]*>/, '').replace(/<\/svg>\s*$/, '');
const BLUE = '#2b44ff';
const svgWrap = (inner, size, opts = {}) => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="${size}" height="${size}">${inner}</svg>`;
// adaptive foreground: artwork scaled into the 66/108 safe zone
const fg = `<g transform="translate(512 512) scale(0.74) translate(-520 -515)">${art}</g>`;
// monochrome: two card silhouettes with the letters cut out
const mono = `<defs><mask id="m"><rect width="1024" height="1024" fill="#fff"/>
  <g fill="none" stroke="#000" stroke-width="46" stroke-linecap="round" stroke-linejoin="round" transform="translate(680 365) rotate(10) scale(.85)"><path d="M0 -175 L8 -128"/><path d="M-135 -82 L135 -82"/><path d="M92 -52 Q45 70 -130 160"/><path d="M-92 -52 Q-40 70 140 160"/></g>
  <g transform="translate(380 630) rotate(-10)"><rect x="-196" y="-246" width="392" height="492" rx="70" fill="#000"/></g>
  </mask><mask id="m2"><rect width="1024" height="1024" fill="#fff"/>
  <g fill="none" stroke="#000" stroke-width="60" stroke-linecap="round" stroke-linejoin="round" transform="translate(380 630) rotate(-10)"><path d="M-115 150 L0 -145 L115 150"/><path d="M-66 54 L66 54"/></g></mask></defs>
  <g transform="translate(640 410) rotate(10)" mask="url(#m)"><rect x="-200" y="-260" width="400" height="520" rx="62" fill="#fff" transform="rotate(-10) translate(0 0)"/></g>
  <g mask="url(#m2)"><g transform="translate(380 630) rotate(-10)"><rect x="-180" y="-230" width="360" height="460" rx="58" fill="#fff"/></g></g>`;
const monoFixed = mono.replace('<g transform="translate(640 410) rotate(10)" mask="url(#m)"><rect x="-200" y="-260" width="400" height="520" rx="62" fill="#fff" transform="rotate(-10) translate(0 0)"/></g>',
  '<g mask="url(#m)"><g transform="translate(640 410) rotate(10)"><rect x="-200" y="-260" width="400" height="520" rx="62" fill="#fff"/></g></g>');
const monoFg = `<g transform="translate(512 512) scale(0.74) translate(-520 -515)">${monoFixed}</g>`;
const notif = `<g transform="translate(512 512) scale(1.05) translate(-520 -515)">${monoFixed}</g>`;
const dens = {mdpi: 1, hdpi: 1.5, xhdpi: 2, xxhdpi: 3, xxxhdpi: 4};

(async () => {
  const b = await chromium.launch();
  const p = await b.newPage();
  async function render(svg, w, h, file, transparent) {
    await p.setViewportSize({width: w, height: h});
    await p.setContent(`<html><body style="margin:0;background:${transparent ? 'transparent' : BLUE}">${svg}</body></html>`);
    fs.mkdirSync(path.dirname(file), {recursive: true});
    await p.screenshot({path: file, omitBackground: !!transparent, clip: {x: 0, y: 0, width: w, height: h}});
  }
  for (const [d, k] of Object.entries(dens)) {
    const L = Math.round(48 * k), F = Math.round(108 * k), N = Math.round(24 * k);
    const dir = path.join(res, 'mipmap-' + d);
    // legacy square icon with rounded corners and round icon
    await render(`<div style="width:${L}px;height:${L}px;border-radius:${Math.round(L * .22)}px;overflow:hidden">${svgWrap(full.replace(/^[\s\S]*?<svg[^>]*>/, '').replace(/<\/svg>\s*$/, ''), L)}</div>`, L, L, path.join(dir, 'ic_launcher.png'), true);
    await render(`<div style="width:${L}px;height:${L}px;border-radius:50%;overflow:hidden">${svgWrap(full.replace(/^[\s\S]*?<svg[^>]*>/, '').replace(/<\/svg>\s*$/, ''), L)}</div>`, L, L, path.join(dir, 'ic_launcher_round.png'), true);
    await render(svgWrap(fg, F), F, F, path.join(dir, 'ic_launcher_foreground.png'), true);
    await render(svgWrap(monoFg, F), F, F, path.join(dir, 'ic_launcher_monochrome.png'), true);
    await render(svgWrap(notif, N), N, N, path.join(res, 'drawable-' + d, 'ic_stat_notify.png'), true);
  }
  // splash screens: blue with the cards in the middle
  for (const f of fs.readdirSync(res).filter(x => x.startsWith('drawable')).map(x => path.join(res, x, 'splash.png')).filter(fs.existsSync)) {
    const {w, h} = await (async () => { const buf = fs.readFileSync(f); return {w: buf.readUInt32BE(16), h: buf.readUInt32BE(20)}; })();
    const s = Math.round(Math.min(w, h) * 0.5);
    await render(`<div style="width:${w}px;height:${h}px;display:grid;place-items:center">${svgWrap(`<g transform="translate(512 512) scale(0.95) translate(-520 -515)">${art}</g>`, s)}</div>`, w, h, f, false);
  }
  await b.close();
  console.log('icons and splash rendered');
})();
