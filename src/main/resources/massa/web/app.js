'use strict';
// Interface do MASSA: JavaScript puro; dados entram no DOM so por textContent.
// O token vai no cookie HttpOnly definido pelo servidor; nada e guardado no navegador.

const estado = { execucao: null, eventos: null, fontes: [], config: null };
const ETAPAS = ['leitura', 'anotacao', 'priorizacao', 'enriquecimento', 'exportacao'];
const NOMES_ETAPA = { leitura: 'Leitura', anotacao: 'Anotação', priorizacao: 'Priorização',
  enriquecimento: 'Enriquecimento', exportacao: 'Exportação' };

function el(tag, attrs, texto) {
  const e = document.createElement(tag);
  if (attrs) for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v);
  if (texto !== undefined && texto !== null) e.textContent = String(texto);
  return e;
}

function limpar(no) { while (no.firstChild) no.removeChild(no.firstChild); }

async function api(caminho, opcoes) {
  const r = await fetch(caminho, Object.assign({ credentials: 'same-origin' }, opcoes || {}));
  if (!r.ok) {
    let msg = r.status + ' ' + r.statusText;
    try { const j = await r.json(); if (j && (j.error || j.title)) msg = j.error || j.title; } catch (e) { /* corpo nao e JSON */ }
    throw new Error(msg);
  }
  if (r.status === 204) return null;
  return r.json();
}

function mostrar(tela) {
  for (const s of document.querySelectorAll('.tela')) s.hidden = s.id !== 'tela-' + tela;
  for (const b of document.querySelectorAll('nav button')) b.classList.toggle('ativa', b.dataset.tela === tela);
  const ao = { config: carregarConfig, historico: carregarHistorico };
  if (ao[tela]) ao[tela]().catch(erroGeral);
  document.dispatchEvent(new CustomEvent('massa:tela', { detail: tela }));
}

function erroGeral(e) { document.getElementById('nova-erro').textContent = e.message; }

// ---------- Configuracao ----------
async function carregarConfig() {
  const asm = document.querySelector('#form-nova [name=assembly]').value || 'GRCh38';
  const [fontes, cfg] = await Promise.all([api('/api/sources?assembly=' + encodeURIComponent(asm)),
    estado.config ? Promise.resolve(estado.config) : api('/api/config')]);
  const marcadas = new Set(estado.fontes.length ? estado.fontes
    : fontes.filter(f => f.default && f.installed).map(f => f.name));
  const corpo = document.querySelector('#tabela-fontes tbody');
  limpar(corpo);
  for (const f of fontes) {
    const tr = el('tr');
    const caixa = el('input', { type: 'checkbox', 'data-fonte': f.name });
    caixa.checked = marcadas.has(f.name);
    caixa.disabled = !f.installed;
    caixa.addEventListener('change', lerFontes);
    const td = el('td'); td.appendChild(caixa); tr.appendChild(td);
    tr.appendChild(el('td', null, f.name + (f.online ? ' (online)' : '')));
    tr.appendChild(el('td', null, f.version || '-'));
    tr.appendChild(el('td', null, f.installed ? 'sim' : 'não'));
    tr.appendChild(el('td', null, f.license || '-'));
    corpo.appendChild(tr);
  }
  lerFontes();
  if (!estado.config) {
    estado.config = cfg;
    document.getElementById('cfg-max-af').value = cfg.max_af;
    const imp = document.getElementById('cfg-impactos');
    for (const i of ['HIGH', 'MODERATE', 'LOW', 'MODIFIER']) {
      const c = el('input', { type: 'checkbox', 'data-impacto': i });
      c.checked = cfg.impacts.includes(i);
      const l = el('label'); l.appendChild(c); l.appendChild(document.createTextNode(' ' + i)); imp.appendChild(l);
    }
    const pesos = document.getElementById('cfg-pesos');
    for (const [k, v] of Object.entries(cfg.weights)) {
      const l = el('label', null, k + ' ');
      l.appendChild(el('input', { type: 'number', min: '0', max: '1', step: '0.05', 'data-peso': k, value: String(v) }));
      pesos.appendChild(l);
    }
  }
}

function lerFontes() {
  estado.fontes = [...document.querySelectorAll('[data-fonte]')].filter(c => c.checked).map(c => c.dataset.fonte);
}

function configEscolhida() {
  if (!estado.config) return null;
  const weights = {};
  for (const c of document.querySelectorAll('[data-peso]')) weights[c.dataset.peso] = Number(c.value);
  return {
    max_af: Number(document.getElementById('cfg-max-af').value),
    impacts: [...document.querySelectorAll('[data-impacto]')].filter(c => c.checked).map(c => c.dataset.impacto),
    weights
  };
}

// ---------- Nova analise ----------
async function enviar(ev) {
  ev.preventDefault();
  const form = ev.target;
  const erro = document.getElementById('nova-erro');
  erro.textContent = '';
  const dados = new FormData();
  dados.append('input_type', form.input_type.value);
  dados.append('assembly', form.assembly.value);
  dados.append('input', form.input.files[0]);
  if (form.bed.files[0]) dados.append('bed', form.bed.files[0]);
  if (form.ped.files[0]) dados.append('ped', form.ped.files[0]);
  dados.append('hpo', form.hpo.value);
  dados.append('allow_online', form.allow_online.checked ? 'true' : 'false');
  if (estado.fontes.length) dados.append('sources', estado.fontes.join(','));
  const cfg = configEscolhida();
  if (cfg) dados.append('config', JSON.stringify(cfg));
  try {
    const run = await api('/api/runs', { method: 'POST', body: dados });
    acompanhar(run.id);
    mostrar('progresso');
  } catch (e) {
    erro.textContent = 'Não foi possível iniciar: ' + e.message;
  }
}

// ---------- Progresso ----------
function montarEtapas() {
  const lista = document.getElementById('prog-etapas');
  limpar(lista);
  for (const e of ETAPAS) {
    const li = el('li', { 'data-etapa': e }, NOMES_ETAPA[e]);
    const barra = el('span', { class: 'barra' });
    barra.appendChild(el('span'));
    li.appendChild(barra);
    lista.appendChild(li);
  }
}

function marcarEtapa(atual, concluida) {
  const idx = ETAPAS.indexOf(atual);
  ETAPAS.forEach((e, i) => {
    const barra = document.querySelector('[data-etapa="' + e + '"] .barra > span');
    if (!barra) return;
    barra.style.width = (concluida || i < idx) ? '100%' : (i === idx ? '50%' : '0');
  });
}

function acompanhar(id) {
  if (estado.eventos) estado.eventos.close();
  estado.execucao = id;
  document.getElementById('prog-execucao').textContent = 'Execução ' + id;
  document.getElementById('prog-estado').textContent = 'na fila';
  document.getElementById('prog-cancelar').disabled = false;
  montarEtapas();
  const fonte = new EventSource('/api/runs/' + encodeURIComponent(id) + '/events');
  estado.eventos = fonte;
  fonte.addEventListener('progress', m => {
    const d = JSON.parse(m.data);
    document.getElementById('prog-estado').textContent = 'em andamento';
    document.getElementById('prog-variantes').textContent = String(d.variants_done);
    const erros = Object.entries(d.errors_by_source || {}).filter(([, n]) => n > 0);
    document.getElementById('prog-erros').textContent = erros.length ? erros.map(([f, n]) => f + ': ' + n).join(', ') : 'nenhum';
    marcarEtapa(d.stage, false);
  });
  fonte.addEventListener('done', m => {
    const d = JSON.parse(m.data);
    document.getElementById('prog-estado').textContent = d.status;
    document.getElementById('prog-cancelar').disabled = true;
    if (d.status === 'DONE') marcarEtapa('exportacao', true);
    fonte.close();
    document.dispatchEvent(new CustomEvent('massa:concluida', { detail: { id, status: d.status } }));
  });
}

async function cancelar() {
  if (!estado.execucao) return;
  try {
    await api('/api/runs/' + encodeURIComponent(estado.execucao) + '/cancel', { method: 'POST' });
  } catch (e) {
    document.getElementById('prog-estado').textContent = 'erro ao cancelar: ' + e.message;
  }
}

// ---------- Historico ----------
async function carregarHistorico() {
  const sec = document.getElementById('tela-historico');
  const runs = await api('/api/runs');
  let tabela = sec.querySelector('table');
  if (tabela) tabela.remove();
  tabela = el('table');
  const cab = el('tr');
  for (const t of ['Data', 'Entrada', 'Build', 'Variantes', 'Estado', 'Ações']) cab.appendChild(el('th', null, t));
  const thead = el('thead'); thead.appendChild(cab); tabela.appendChild(thead);
  const corpo = el('tbody');
  for (const r of runs) {
    const tr = el('tr');
    tr.appendChild(el('td', null, new Date(r.created_at).toLocaleString('pt-BR')));
    tr.appendChild(el('td', null, r.input_name));
    tr.appendChild(el('td', null, r.assembly));
    tr.appendChild(el('td', null, r.variants));
    tr.appendChild(el('td', null, r.state));
    const acoes = el('td');
    const abrir = el('button', { type: 'button' }, 'Abrir');
    abrir.addEventListener('click', () => abrirExecucao(r));
    const apagar = el('button', { type: 'button' }, 'Apagar');
    apagar.addEventListener('click', async () => {
      if (!window.confirm('Apagar a execução e todos os arquivos dela?')) return;
      await api('/api/runs/' + encodeURIComponent(r.id), { method: 'DELETE' });
      carregarHistorico().catch(erroGeral);
    });
    acoes.appendChild(abrir); acoes.appendChild(apagar);
    tr.appendChild(acoes);
    corpo.appendChild(tr);
  }
  tabela.appendChild(corpo);
  sec.appendChild(tabela);
}

function abrirExecucao(r) {
  estado.execucao = r.id;
  document.dispatchEvent(new CustomEvent('massa:abrir', { detail: r }));
  if (r.state === 'DONE') mostrar('variantes'); else { acompanhar(r.id); mostrar('progresso'); }
}

document.addEventListener('DOMContentLoaded', () => {
  for (const b of document.querySelectorAll('nav button')) b.addEventListener('click', () => mostrar(b.dataset.tela));
  document.getElementById('form-nova').addEventListener('submit', enviar);
  document.getElementById('prog-cancelar').addEventListener('click', cancelar);
  montarEtapas();
});
