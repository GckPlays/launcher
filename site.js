const $ = id => document.getElementById(id);
const parado = matchMedia('(prefers-reduced-motion: reduce)');

// Troca o conteúdo da direita com uma transição curta.
let atual = $('inicio');
let trocando = false;
function mostrar(id) {
  const nova = $(id);
  if (trocando || nova === atual) return;
  trocando = true;
  atual.classList.add('sai');
  setTimeout(() => {
    atual.hidden = true;
    atual.classList.remove('sai', 'entra');
    nova.hidden = false;
    nova.classList.add('entra');
    atual = nova;
    trocando = false;
    const suave = parado.matches ? 'auto' : 'smooth';
    if (id === 'inicio') scrollTo({ top: 0, behavior: suave });
    else {
      nova.querySelector('h2').focus({ preventScroll: true });
      const r = nova.getBoundingClientRect();
      if (r.top < 0 || r.bottom > innerHeight) nova.scrollIntoView({ block: 'start', behavior: suave });
    }
  }, parado.matches ? 0 : 180);
}

// 'sim', 'nao' ou 'talvez' (sem resposta do GitHub: o link continua funcionando).
let publicado = 'talvez';
$('windows').addEventListener('click', e => {
  if (publicado === 'nao') { e.preventDefault(); mostrar('sem-versao'); }
  else mostrar('baixando');
  impulso = 1;
});
$('android').addEventListener('click', () => {
  if ($('android').dataset.link) location.href = $('android').dataset.link;
  else mostrar('aguarde');
  impulso = 1;
});
document.querySelectorAll('.voltar').forEach(b => b.addEventListener('click', () => mostrar('inicio')));

// A última Release diz a versão e quais arquivos existem. O Android só libera quando o APK estiver nela.
fetch('https://api.github.com/repos/GckPlays/launcher/releases/latest').then(async r => {
  const arquivos = r.ok ? (await r.json()) : null;
  if (!arquivos && r.status !== 404) return;
  const achar = nome => arquivos?.assets.find(a => a.name === nome);
  const zip = achar('GCK-Launcher.zip');
  publicado = zip ? 'sim' : 'nao';
  $('versao').textContent = zip
    ? `Versão ${arquivos.tag_name.replace(/^v/, '')} para Windows 10 e 11, ${Math.round(zip.size / 1e6)} MB`
    : 'O download para Windows abre em breve';
  const apk = achar('GCK-Launcher.apk');
  if (apk) {
    $('android').dataset.link = 'https://github.com/GckPlays/launcher/releases/latest/download/GCK-Launcher.apk';
    $('android').classList.remove('espera');
    $('android').querySelector('span').remove();
    $('android').querySelector('img').alt = 'Baixar para Android';
  }
}).catch(() => {});

// Câmera: segue o mouse com atraso, balança devagar sozinha e dá um leve zoom ao clicar.
const camadas = [...document.querySelectorAll('[data-camera]')].map(el => ({ el, f: +el.dataset.camera }));
let alvoX = 0, alvoY = 0, x = 0, y = 0, impulso = 0, antes = 0;
addEventListener('pointermove', e => {
  if (e.pointerType !== 'mouse') return;
  alvoX = e.clientX / innerWidth * 2 - 1;
  alvoY = e.clientY / innerHeight * 2 - 1;
});
document.documentElement.addEventListener('pointerleave', () => { alvoX = alvoY = 0; });

function quadro(t) {
  if (parado.matches) { camadas.forEach(c => c.el.style.transform = ''); return; }
  const dt = Math.min(.05, (t - antes) / 1000);
  antes = t;
  const k = 1 - Math.exp(-3.2 * dt);
  x += (alvoX - x) * k;
  y += (alvoY - y) * k;
  impulso *= Math.exp(-3.5 * dt);
  const cx = x + Math.sin(t / 3100) * .35;
  const cy = y + Math.cos(t / 3900) * .35;
  for (const { el, f } of camadas)
    el.style.transform = `translate3d(${(-cx * f).toFixed(2)}px,${(-cy * f * .7).toFixed(2)}px,0) scale(${(1 + impulso * Math.abs(f) * .0016).toFixed(4)})`;
  requestAnimationFrame(quadro);
}
requestAnimationFrame(t => { antes = t; quadro(t); });
parado.addEventListener('change', () => { if (!parado.matches) requestAnimationFrame(quadro); });
