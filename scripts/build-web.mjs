// Builds www/ for the Android app from src/index.html (the same file is the web version):
// - Google Fonts link -> bundled Nunito (works offline)
// - copies the app icon for the in-app header if needed
import fs from 'node:fs';
import path from 'node:path';
const root = path.resolve(import.meta.dirname, '..');
const www = path.join(root, 'www');
fs.rmSync(www, {recursive: true, force: true});
fs.mkdirSync(path.join(www, 'fonts'), {recursive: true});
const fsrc = path.join(root, 'node_modules/@fontsource/nunito');
let css = '';
for (const w of [500, 600, 700, 800, 900]) {
  const blocks = fs.readFileSync(path.join(fsrc, `${w}.css`), 'utf8').split('/* ').filter(b => /^nunito-(cyrillic|latin|latin-ext)-\d+-normal \*\//.test(b));
  for (let b of blocks) {
    const files = [...b.matchAll(/url\(\.\/files\/([^)]+\.woff2)\)/g)].map(m => m[1]);
    for (const f of files) fs.copyFileSync(path.join(fsrc, 'files', f), path.join(www, 'fonts', f));
    b = b.replace(/src: [^;]+;/, m => 'src: ' + files.map(f => `url(./${f}) format('woff2')`).join(', ') + ';');
    css += '/* ' + b;
  }
}
fs.writeFileSync(path.join(www, 'fonts', 'nunito.css'), css);
let html = fs.readFileSync(path.join(root, 'src/index.html'), 'utf8');
const before = html.length;
html = html.replace(/<link rel="preconnect" href="https:\/\/fonts\.googleapis\.com">\s*\n?/, '')
           .replace(/<link href="https:\/\/fonts\.googleapis\.com[^>]*>/, '<link href="fonts/nunito.css" rel="stylesheet">');
if (html.includes('fonts.googleapis.com')) throw new Error('Google Fonts link still present');
fs.writeFileSync(path.join(www, 'index.html'), html);
console.log('www built:', Math.round(html.length / 1024), 'KB html,', fs.readdirSync(path.join(www, 'fonts')).length, 'font files');
