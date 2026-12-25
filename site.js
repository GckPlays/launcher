const $ = id => document.getElementById(id);

// Quem prefere menos movimento escolhe aqui no site, e a escolha fica guardada no navegador.
const parado = { matches: false };
try { parado.matches = localStorage.getItem('calmo') === '1'; } catch {}
function aplicarCalma() {
  document.documentElement.classList.toggle('calmo', parado.matches);
  $('calma').setAttribute('aria-pressed', parado.matches);
  $('calma').textContent = parado.matches ? 'Ligar animações' : 'Reduzir animações';
}
aplicarCalma();

// ---------- Palavras dos títulos ----------
// Cada palavra pula sozinha. Leitores de tela continuam lendo a frase inteira.
document.querySelectorAll('.titulo').forEach(h => {
  const frase = h.textContent;
  h.setAttribute('aria-label', frase);
  h.replaceChildren(...frase.split(' ').flatMap((p, i) => {
    const palavra = document.createElement('span');
    palavra.className = 'palavra';
    palavra.ariaHidden = 'true';
    palavra.textContent = p;
    palavra.style.setProperty('--i', i);
    palavra.addEventListener('animationend', () => palavra.classList.remove('toque'));
    palavra.addEventListener('pointerenter', () => {
      if (!palavra.getAnimations().some(a => a.playState === 'running')) palavra.classList.add('toque');
    });
    return [palavra, ' '];
  }));
});

// ---------- Troca das telas da direita ----------
let atual = $('inicio');
let trocando = false;
document.querySelectorAll('.tela').forEach(t => [...t.children].forEach((c, n) => c.style.setProperty('--n', n)));

function mostrar(id) {
  const nova = $(id);
  if (trocando || nova === atual) return;
  trocando = true;
  atual.classList.add('sai');
  setTimeout(() => {
    atual.hidden = true;
    atual.classList.remove('sai');
    nova.style.setProperty('--atraso', '0s');
    nova.hidden = false;
    atual = nova;
    trocando = false;
    const suave = parado.matches ? 'auto' : 'smooth';
    if (id === 'inicio') scrollTo({ top: 0, behavior: suave });
    else {
      nova.querySelector('h2').focus({ preventScroll: true });
      const r = $('inicio').parentElement.getBoundingClientRect();
      if (r.top < 0 || r.bottom > innerHeight) nova.scrollIntoView({ block: 'start', behavior: suave });
    }
  }, parado.matches ? 0 : 260 + 45 * (atual.children.length - 1));
}

// ---------- Molas ----------
// Cada mola persegue um alvo e passa um pouco do ponto. Passo fixo: igual em telas de 60 ou 144 Hz.
const molas = [];
function mola(rigidez, atrito, valor = 0) {
  const m = { v: valor, alvo: valor, vel: 0, rigidez, atrito };
  molas.push(m);
  return m;
}
const PASSO = 1 / 240;
function andar(dt) {
  for (let n = Math.max(1, Math.round(dt / PASSO)), h = dt / n; n--;)
    for (const m of molas) {
      m.vel += ((m.alvo - m.v) * m.rigidez - m.vel * m.atrito) * h;
      m.v += m.vel * h;
    }
}

// ---------- Câmera ----------
const cam = { x: mola(30, 6.5), y: mola(30, 6.5), zoom: mola(70, 9) };
const camadas = [...document.querySelectorAll('[data-camera]')].map(el => ({
  el, f: +el.dataset.camera, giro: +(el.dataset.giro || 0)
}));
addEventListener('pointermove', e => {
  if (e.pointerType !== 'mouse') return;
  cam.x.alvo = e.clientX / innerWidth * 2 - 1;
  cam.y.alvo = e.clientY / innerHeight * 2 - 1;
  acordar();
}, { passive: true });
document.documentElement.addEventListener('pointerleave', () => { cam.x.alvo = cam.y.alvo = 0; acordar(); });

// ---------- Botões de gelatina ----------
const botoes = ['windows', 'android'].map(id => {
  const el = $(id);
  const b = { el, tam: mola(320, 13, 1), amassa: mola(420, 12), giro: mola(210, 8), x: mola(200, 14), y: mola(200, 14) };
  const solta = () => { acordar(); b.tam.alvo = 1; b.amassa.alvo = b.giro.alvo = b.x.alvo = b.y.alvo = 0; };
  el.addEventListener('pointerenter', e => {
    if (e.pointerType !== 'mouse') return;
    b.tam.alvo = 1.07;
    b.amassa.vel += 1.6;
    acordar();
  });
  el.addEventListener('pointermove', e => {
    if (e.pointerType !== 'mouse') return;
    const r = el.parentElement.getBoundingClientRect();
    const px = (e.clientX - r.left - el.offsetLeft) / el.offsetWidth * 2 - 1;
    const py = (e.clientY - r.top - el.offsetTop) / el.offsetHeight * 2 - 1;
    b.x.alvo = px * 7;
    b.y.alvo = py * 4;
    b.giro.alvo = px * 2.4;
  });
  el.addEventListener('pointerleave', solta);
  el.addEventListener('pointerdown', () => { b.amassa.alvo = .16; acordar(); });
  for (const fim of ['pointerup', 'pointercancel']) el.addEventListener(fim, () => { b.amassa.alvo = 0; acordar(); });
  el.addEventListener('focus', () => { if (el.matches(':focus-visible')) { b.tam.alvo = 1.07; acordar(); } });
  el.addEventListener('blur', solta);
  return b;
});
const [bWindows, bAndroid] = botoes;

// ---------- Tripulantes ----------
const TRIPULACAO = ['vermelho', 'laranja', 'ciano', 'verde'];
let vez = Math.floor(Math.random() * 4);
function tripulante(tempo, tamanho, altura) {
  if (parado.matches || document.hidden) return;
  const img = new Image();
  img.src = `imagens/tripulante-${TRIPULACAO[vez++ % 4]}.webp`;
  img.alt = '';
  img.style.width = `${tamanho}px`;
  const L = innerWidth, y = innerHeight * altura, ida = Math.random() < .5;
  const de = ida ? -tamanho * 1.5 : L + tamanho * .5, ate = ida ? L + tamanho * .5 : -tamanho * 1.5;
  const volta = (ida ? 1 : -1) * (250 + Math.random() * 200), onda = innerHeight * .09;
  $('ceu').append(img);
  img.animate([0, .25, .5, .75, 1].map(p => ({
    transform: `translate3d(${de + (ate - de) * p}px,${y + Math.sin(p * Math.PI * 2) * onda}px,0) rotate(${volta * p}deg)`
  })), { duration: tempo }).finished.finally(() => img.remove());
}
(function passeio(primeiro) {
  setTimeout(() => {
    tripulante(13000 + Math.random() * 6000, 60 + Math.random() * 70, .1 + Math.random() * .7);
    passeio();
  }, primeiro ? 2200 : 8000 + Math.random() * 7000);
})(true);

// ---------- Cliques ----------
// 'sim', 'nao' ou 'talvez' (sem resposta do GitHub: o link continua funcionando).
let publicado = 'talvez';
$('windows').addEventListener('click', e => {
  bWindows.amassa.vel += 5;
  cam.zoom.vel += .5;
  acordar();
  if (publicado === 'nao') { e.preventDefault(); mostrar('sem-versao'); return; }
  mostrar('baixando');
  for (let n = 0; n < 3; n++) setTimeout(tripulante, n * 180, 2400 + n * 200, 90 + n * 14, .14 + n * .26);
});
$('android').addEventListener('click', () => {
  if ($('android').dataset.link) { bAndroid.amassa.vel += 5; location.href = $('android').dataset.link; return; }
  bAndroid.giro.vel += 150; // balança a cabeça: ainda não
  acordar();
  mostrar('aguarde');
});
document.querySelectorAll('.voltar').forEach(b => b.addEventListener('click', () => mostrar('inicio')));

// A última Release diz a versão e quais arquivos existem. O Android só libera quando o APK estiver nela.
fetch('https://api.github.com/repos/GckPlays/launcher/releases/latest').then(async r => {
  const versao = r.ok ? await r.json() : null;
  if (!versao && r.status !== 404) return;
  const achar = nome => versao?.assets.find(a => a.name === nome);
  const zip = achar('GCK-Launcher.zip');
  publicado = zip ? 'sim' : 'nao';
  $('versao').textContent = zip
    ? `Versão ${versao.tag_name.replace(/^v/, '')} para Windows 10 e 11, ${Math.round(zip.size / 1e6)} MB`
    : 'O download para Windows abre em breve';
  if (achar('GCK-Launcher.apk')) {
    const a = $('android');
    a.dataset.link = 'https://github.com/GckPlays/launcher/releases/latest/download/GCK-Launcher.apk';
    a.classList.remove('espera');
    a.querySelector('span').remove();
    a.querySelector('img').src = 'imagens/android.webp';
    a.querySelector('img').alt = 'Baixar para Android';
  }
}).catch(() => {});

// ---------- Quadro a quadro ----------
// Só roda enquanto alguma mola se mexe. Com tudo parado, não gasta nada.
let antes = 0, acordado = false, lentos = 0, vistos = 0, leve = false;
function acordar() {
  if (acordado || parado.matches) return;
  acordado = true;
  requestAnimationFrame(t => { antes = t - 16; quadro(t); });
}
function quadro(t) {
  const passou = t - antes;
  andar(Math.min(.05, Math.max(.001, passou / 1000)));
  // Quadros demorados demais: o fundo, que é a peça mais cara, para de andar.
  if (!leve && ++vistos > 30) {
    lentos += passou > 24 ? 1 : 0;
    if (vistos === 90) {
      if (lentos > 15) { leve = true; document.querySelector('.fundo').style.transform = ''; }
      vistos = lentos = 0;
    }
  }
  antes = t;
  const quieto = molas.every(m => Math.abs(m.alvo - m.v) < .0006 && Math.abs(m.vel) < .003);
  if (quieto) for (const m of molas) { m.v = m.alvo; m.vel = 0; }
  const cx = cam.x.v, cy = cam.y.v, n = v => v.toFixed(3);
  for (const { el, f, giro } of camadas) {
    if (leve && f < 0) continue;
    el.style.transform = `translate3d(${n(-cx * f)}px,${n(-cy * f * .75)}px,0) rotate(${n(cx * giro)}deg) scale(${n(1 + cam.zoom.v * f * .013)})`;
  }
  for (const { el, tam, amassa, giro, x, y } of botoes)
    el.style.transform = `translate(${n(x.v)}px,${n(y.v)}px) rotate(${n(giro.v)}deg) scale(${n(tam.v * (1 + amassa.v * .55))},${n(tam.v * (1 - amassa.v))})`;
  if (quieto || parado.matches) acordado = false;
  else requestAnimationFrame(quadro);
}
$('calma').addEventListener('click', () => {
  parado.matches = !parado.matches;
  try { localStorage.setItem('calmo', parado.matches ? '1' : '0'); } catch {}
  aplicarCalma();
  for (const { el } of [...camadas, ...botoes]) el.style.transform = '';
  $('ceu').replaceChildren();
});
// A câmera treme quando a logo bate no chão.
setTimeout(() => { cam.y.vel -= 5; cam.zoom.vel -= .18; bWindows.amassa.vel += 2.5; bAndroid.amassa.vel += 2.5; acordar(); }, 420);
