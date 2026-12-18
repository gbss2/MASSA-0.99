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

// ---------- Variantes ----------
const COLUNAS = [
  ['rank', 'Rank', 'rank'], ['vkey', 'Variante', null], ['gene', 'Gene', 'gene'], ['consequence', 'Consequência', null],
  ['af', 'AF (gnomAD)', 'af'], ['clinvar', 'ClinVar', null], ['stars', 'Estrelas', null], ['score', 'Score', 'score'],
  ['points', 'Pontos', 'points'], ['label', 'Classe', null]
];
const tabela = { pagina: 1, tamanho: 50, sort: 'rank', dir: 'asc', total: 0 };

function celula(v) {
  if (v === null || v === undefined) return '—';
  if (typeof v === 'object' && v.status) return v.status === 'NOT_QUERIED' ? 'n/c' : (v.status === 'ERROR' ? 'erro' : '—');
  if (typeof v === 'number' && !Number.isInteger(v)) return v.toFixed(3);
  return String(v);
}

function rotuloClasse(l) { return l ? l + ' (sugestão)' : '—'; }

async function carregarVariantes() {
  const id = estado.execucao;
  if (!id) return;
  document.getElementById('var-execucao').textContent = 'Execução ' + id;
  const f = document.getElementById('var-filtros');
  const q = new URLSearchParams({ page: tabela.pagina, size: tabela.tamanho, sort: tabela.sort, dir: tabela.dir });
  for (const n of ['gene', 'min_score', 'class', 'passed']) if (f[n].value) q.set(n, f[n].value);
  const dados = await api('/api/runs/' + encodeURIComponent(id) + '/variants?' + q.toString());
  tabela.total = dados.total;
  const cab = document.querySelector('#tabela-variantes thead');
  limpar(cab);
  const trc = el('tr');
  for (const [, titulo, ordem] of COLUNAS) {
    const th = el('th', ordem ? { class: 'ordenavel' } : null, titulo + (ordem === tabela.sort ? (tabela.dir === 'asc' ? ' ▲' : ' ▼') : ''));
    if (ordem) th.addEventListener('click', () => {
      tabela.dir = tabela.sort === ordem && tabela.dir === 'asc' ? 'desc' : 'asc';
      tabela.sort = ordem; tabela.pagina = 1;
      carregarVariantes().catch(erroGeral);
    });
    trc.appendChild(th);
  }
  cab.appendChild(trc);
  const corpo = document.querySelector('#tabela-variantes tbody');
  limpar(corpo);
  for (const r of dados.rows) {
    const tr = el('tr', { class: 'clicavel' });
    for (const [campo] of COLUNAS) tr.appendChild(el('td', null, campo === 'label' ? rotuloClasse(r.label) : celula(r[campo])));
    tr.addEventListener('click', () => detalhe(r.vkey).catch(erroGeral));
    corpo.appendChild(tr);
  }
  const paginas = Math.max(1, Math.ceil(dados.total / tabela.tamanho));
  document.getElementById('var-pagina').textContent = 'página ' + tabela.pagina + ' de ' + paginas + ' (' + dados.total + ' variantes)';
  document.getElementById('var-anterior').disabled = tabela.pagina <= 1;
  document.getElementById('var-proxima').disabled = tabela.pagina >= paginas;
}

function secao(painel, titulo) { painel.appendChild(el('h3', null, titulo)); }

function link(href, texto) {
  const a = el('a', { href, target: '_blank', rel: 'noopener noreferrer' }, texto);
  return a;
}

async function detalhe(vkey) {
  const d = await api('/api/runs/' + encodeURIComponent(estado.execucao) + '/variants/' + encodeURIComponent(vkey));
  const p = document.getElementById('var-detalhe');
  limpar(p);
  p.hidden = false;
  p.appendChild(el('h2', null, d.vkey + (d.input_id ? ' (' + d.input_id + ')' : '')));
  const fechar = el('button', { type: 'button' }, 'Fechar');
  fechar.addEventListener('click', () => { p.hidden = true; });
  p.appendChild(fechar);
  if (d.classification) {
    p.appendChild(el('p', null, 'Classe: ' + rotuloClasse(d.classification.label) + ' com ' + d.classification.points + ' pontos'));
    p.appendChild(el('p', { class: 'legenda' }, d.classification.disclaimer));
  }
  if (d.ranking) p.appendChild(el('p', null, d.ranking.explain));
  document.dispatchEvent(new CustomEvent('massa:detalhe', { detail: { painel: p, variante: d } }));
  secao(p, 'Evidências');
  const te = el('table');
  const h = el('tr');
  for (const t of ['Código', 'Estado', 'Pontos', 'Justificativa', 'Fontes']) h.appendChild(el('th', null, t));
  te.appendChild(h);
  for (const e of d.evidence) {
    const tr = el('tr');
    for (const v of [e.code, e.state, e.points, e.rationale, e.source_ids.join(', ')]) tr.appendChild(el('td', null, v));
    te.appendChild(tr);
  }
  p.appendChild(te);
  secao(p, 'Anotações por fonte');
  for (const [fonte, info] of Object.entries(d.annotations)) {
    p.appendChild(el('h4', null, fonte + (info.version ? ' (' + info.version + ')' : '')));
    const t = el('table');
    for (const [campo, valor] of Object.entries(info.fields)) {
      if (campo === 'vep.all_transcripts_json') continue;
      const tr = el('tr');
      tr.appendChild(el('td', null, campo));
      tr.appendChild(el('td', null, celula(valor)));
      t.appendChild(tr);
    }
    p.appendChild(t);
  }
  if (Array.isArray(d.transcripts) && d.transcripts.length) {
    secao(p, 'Transcritos');
    const t = el('table');
    for (const tx of d.transcripts) {
      const tr = el('tr');
      tr.appendChild(el('td', null, JSON.stringify(tx)));
      t.appendChild(tr);
    }
    p.appendChild(t);
  }
  if (d.genotypes.length) {
    secao(p, 'Genótipos');
    const t = el('table');
    for (const g of d.genotypes) {
      const tr = el('tr');
      for (const v of [g.sample, g.gt, 'DP ' + celula(g.dp), 'GQ ' + celula(g.gq)]) tr.appendChild(el('td', null, v));
      t.appendChild(tr);
    }
    p.appendChild(t);
  }
  rascunhoAcmg(p, d);
  const lit = (d.literature || []).filter(c => c.verified);
  if (lit.length) {
    secao(p, 'Literatura (rascunho — requer revisão)');
    const ul = el('ul');
    for (const c of lit) {
      const li = el('li', null, c.claim + ' ');
      for (const pmid of c.pmids) {
        if (!/^\d{1,9}$/.test(pmid)) continue;
        li.appendChild(link('https://pubmed.ncbi.nlm.nih.gov/' + pmid + '/', 'PMID ' + pmid));
        li.appendChild(document.createTextNode(' '));
      }
      ul.appendChild(li);
    }
    p.appendChild(ul);
  }
  secao(p, 'Links externos');
  const ul = el('ul');
  const nomes = { clinvar: 'ClinVar', gnomad: 'gnomAD', ensembl: 'Ensembl', dbsnp: 'dbSNP' };
  for (const [k, href] of Object.entries(d.links)) {
    if (!/^https:\/\//.test(href)) continue;
    const li = el('li'); li.appendChild(link(href, nomes[k] || k)); ul.appendChild(li);
  }
  p.appendChild(ul);
  p.scrollIntoView({ behavior: 'smooth' });
}

// ---------- Enriquecimento ----------
// identificador do espaco de nomes SVG (nao e buscado na rede)
const SVG = 'http://www.w3.org/2000/svg';

function svg(tag, attrs, texto) {
  const e = document.createElementNS(SVG, tag);
  for (const [k, v] of Object.entries(attrs || {})) e.setAttribute(k, String(v));
  if (texto !== undefined) e.textContent = String(texto);
  return e;
}

async function carregarEnriquecimento() {
  const id = estado.execucao;
  if (!id) return;
  document.getElementById('enr-execucao').textContent = 'Execução ' + id;
  const linhas = await api('/api/runs/' + encodeURIComponent(id) + '/enrichment');
  const graf = document.getElementById('enr-grafico');
  limpar(graf);
  const top = linhas.filter(l => typeof l.q === 'number' && l.q > 0).slice(0, 20);
  if (top.length) {
    const max = Math.max(...top.map(l => -Math.log10(l.q)), 1);
    const alt = 22, esq = 320, larg = 360;
    const g = svg('svg', { width: esq + larg + 60, height: top.length * alt + 30, role: 'img',
      'aria-label': 'Os 20 conjuntos com menor q, comprimento = -log10(q)' });
    top.forEach((l, i) => {
      const y = i * alt + 4;
      const v = -Math.log10(l.q);
      g.appendChild(svg('text', { x: esq - 6, y: y + 14, 'text-anchor': 'end', 'font-size': 12 },
        (l.description || l.term_id).slice(0, 48)));
      g.appendChild(svg('rect', { x: esq, y, width: Math.max(1, v / max * larg), height: alt - 6, fill: '#2b5c8a' }));
      g.appendChild(svg('text', { x: esq + v / max * larg + 4, y: y + 14, 'font-size': 11 }, v.toFixed(2)));
    });
    g.appendChild(svg('text', { x: esq, y: top.length * alt + 24, 'font-size': 12 }, '−log10(q)'));
    graf.appendChild(g);
  } else {
    graf.appendChild(el('p', null, 'Nenhum resultado de enriquecimento nesta execução.'));
  }
  const cab = document.querySelector('#tabela-enr thead');
  limpar(cab);
  const tr = el('tr');
  for (const t of ['Coleção', 'Termo', 'Descrição', 'k/K', 'n/N', 'p', 'q', 'Genes']) tr.appendChild(el('th', null, t));
  cab.appendChild(tr);
  const corpo = document.querySelector('#tabela-enr tbody');
  limpar(corpo);
  for (const l of linhas) {
    const r = el('tr');
    for (const v of [l.collection, l.term_id, l.description, l.k + '/' + l.big_k, l.n + '/' + l.big_n,
      celula(l.p), celula(l.q), l.genes]) r.appendChild(el('td', null, v));
    corpo.appendChild(r);
  }
}

// ---------- Exportacao e genoma ----------
function baixar(formato) {
  if (!estado.execucao) return;
  const a = el('a', { href: '/api/runs/' + encodeURIComponent(estado.execucao) + '/export?format=' + encodeURIComponent(formato),
    download: '' });
  document.body.appendChild(a);
  a.click();
  a.remove();
}

let infoServidor = null;

async function botaoGenoma(painel, v) {
  if (!infoServidor) infoServidor = await api('/api/info');
  const run = await api('/api/runs/' + encodeURIComponent(estado.execucao));
  if (!infoServidor.igv || !(infoServidor.fasta || run.allow_online)) return;
  const b = el('button', { type: 'button' }, 'Ver no genoma');
  b.addEventListener('click', () => abrirIgv(v, run));
  painel.appendChild(b);
}

function carregarIgvJs() {
  if (window.igv) return Promise.resolve();
  return new Promise((ok, falha) => {
    const s = el('script', { src: '/vendor/igv.min.js' });
    s.addEventListener('load', ok);
    s.addEventListener('error', () => falha(new Error('igv.js nao encontrado')));
    document.body.appendChild(s);
  });
}

async function abrirIgv(v, run) {
  await carregarIgvJs();
  const div = document.getElementById('igv');
  limpar(div);
  div.hidden = false;
  const base = '/api/runs/' + encodeURIComponent(run.id) + '/track/';
  const opcoes = {
    locus: v.chrom + ':' + Math.max(1, v.pos - 50) + '-' + (v.pos + 50),
    tracks: [{ name: 'MASSA', type: 'variant', format: 'vcf', url: base + 'massa.vcf.gz', indexURL: base + 'massa.vcf.gz.tbi' }]
  };
  if (infoServidor.fasta) {
    opcoes.reference = { id: run.assembly, fastaURL: '/api/reference/genome.fa', indexURL: '/api/reference/genome.fa.fai' };
  } else {
    opcoes.genome = run.assembly === 'GRCh37' ? 'hg19' : 'hg38';
  }
  await window.igv.createBrowser(div, opcoes);
}

document.addEventListener('massa:detalhe', e => botaoGenoma(e.detail.painel, e.detail.variante).catch(erroGeral));
document.addEventListener('massa:tela', e => { if (e.detail === 'enriquecimento') carregarEnriquecimento().catch(erroGeral); });

document.addEventListener('massa:tela', e => { if (e.detail === 'variantes') { tabela.pagina = 1; carregarVariantes().catch(erroGeral); } });

document.addEventListener('DOMContentLoaded', () => {
  document.getElementById('var-filtros').addEventListener('submit', ev => {
    ev.preventDefault(); tabela.pagina = 1; carregarVariantes().catch(erroGeral);
  });
  for (const b of document.querySelectorAll('[data-formato]')) b.addEventListener('click', () => baixar(b.dataset.formato));
  document.getElementById('var-anterior').addEventListener('click', () => { tabela.pagina--; carregarVariantes().catch(erroGeral); });
  document.getElementById('var-proxima').addEventListener('click', () => { tabela.pagina++; carregarVariantes().catch(erroGeral); });
});

document.addEventListener('DOMContentLoaded', () => {
  for (const b of document.querySelectorAll('nav button')) b.addEventListener('click', () => mostrar(b.dataset.tela));
  document.getElementById('form-nova').addEventListener('submit', enviar);
  document.getElementById('prog-cancelar').addEventListener('click', cancelar);
  montarEtapas();
});

// ---------- Curadoria de fenotipo (proposta; o usuario confirma) ----------
async function curarHpo() {
  const asm = document.querySelector('#form-nova [name=assembly]').value;
  if (!asm) throw new Error('Escolha o build do genoma antes de sugerir termos.');
  const texto = document.getElementById('texto-clinico').value;
  const r = await api('/api/hpo/curate', { method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ assembly: asm, text: texto }) });
  const ul = document.getElementById('lista-curadoria');
  limpar(ul);
  if (!r.accepted) { ul.appendChild(el('li', null, 'Resposta do modelo rejeitada: ' + r.reject_reason)); return; }
  for (const t of r.terms) {
    const li = el('li');
    const cx = el('input', { type: 'checkbox', value: t.hpo_id });
    li.appendChild(cx);
    li.appendChild(document.createTextNode(' ' + t.hpo_id + ' ' + t.label + ' — "' + t.evidence_span + '"'));
    ul.appendChild(li);
  }
  for (const t of r.negated) ul.appendChild(el('li', { class: 'legenda' }, 'Negado (não usado): ' + t.hpo_id + ' ' + t.label));
  if (r.discarded) ul.appendChild(el('li', { class: 'legenda' }, r.discarded + ' sugestão(ões) descartada(s) pela validação.'));
  document.getElementById('btn-usar-termos').hidden = r.terms.length === 0;
}

function usarTermos() {
  const campo = document.querySelector('#form-nova [name=hpo]');
  const atuais = campo.value.split(',').map(x => x.trim()).filter(Boolean);
  for (const cx of document.querySelectorAll('#lista-curadoria input[type=checkbox]:checked')) {
    if (!atuais.includes(cx.value)) atuais.push(cx.value);
  }
  campo.value = atuais.join(', ');
}

document.getElementById('btn-curar').addEventListener('click', () => curarHpo().catch(erroGeral));
document.getElementById('btn-usar-termos').addEventListener('click', usarTermos);

// ---------- Rascunho de justificativa ACMG (revisao humana obrigatoria) ----------
function rascunhoAcmg(p, d) {
  if (!d.classification) return;
  const caminho = '/api/runs/' + encodeURIComponent(estado.execucao) + '/variants/' + encodeURIComponent(d.vkey) + '/draft';
  secao(p, 'Justificativa ACMG (rascunho — requer revisão)');
  if (!d.draft) {
    const b = el('button', { type: 'button' }, 'Gerar rascunho com o modelo configurado');
    b.addEventListener('click', () => api(caminho, { method: 'POST' }).then(r => {
      if (!r.accepted) throw new Error('Resposta do modelo rejeitada: ' + r.reject_reason);
      return detalhe(d.vkey);
    }).catch(erroGeral));
    p.appendChild(b);
    return;
  }
  const c = d.draft.content || {};
  p.appendChild(el('p', null, 'Estado: ' + d.draft.status + (d.draft.reviewer ? ' por ' + d.draft.reviewer : '')));
  if (c.summary) p.appendChild(el('p', null, c.summary));
  const ul = el('ul');
  for (const x of (c.criteria || [])) ul.appendChild(el('li', null, x.code + ': ' + x.justification + ' [' + (x.source_ids || []).join(', ') + ']'));
  p.appendChild(ul);
  if (d.draft.edited_text) p.appendChild(el('p', null, 'Texto revisado: ' + d.draft.edited_text));
  if (d.draft.status !== 'RASCUNHO') return;
  const revisor = el('input', { type: 'text', placeholder: 'Nome do revisor', maxlength: '100' });
  const texto = el('textarea', { rows: '3', placeholder: 'Texto editado (opcional)', maxlength: '10000' });
  p.appendChild(revisor);
  p.appendChild(texto);
  for (const [acao, rotulo] of [['approve', 'Aprovar'], ['reject', 'Rejeitar']]) {
    const b = el('button', { type: 'button' }, rotulo);
    b.addEventListener('click', () => {
      if (!revisor.value.trim()) { erroGeral(new Error('Informe o nome do revisor.')); return; }
      api(caminho + '/review', { method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ reviewer: revisor.value.trim(), action: acao, edited_text: texto.value || null }) })
        .then(() => detalhe(d.vkey)).catch(erroGeral);
    });
    p.appendChild(b);
  }
}
