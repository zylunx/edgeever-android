import { Crepe } from '@milkdown/crepe';
import '@milkdown/crepe/theme/common/style.css';
import '@milkdown/crepe/theme/frame.css';
// 样式模块：顺序即层叠顺序，主题变量必须最先定义，交互态最后覆盖
import './css/base.css';
import './css/theme-light.css';
import './css/theme-dark.css';
import './css/typography.css';
import './css/blockquote.css';
import './css/list.css';
import './css/inline.css';
import './css/code-block.css';
import './css/table.css';
import './css/image.css';
import './css/math.css';
import './css/mermaid.css';
import './css/editor-interaction.css';
import { editorViewCtx, parserCtx } from '@milkdown/kit/core';
import { $prose } from '@milkdown/kit/utils';
import { Plugin, TextSelection } from '@milkdown/kit/prose/state';
import { Decoration, DecorationSet } from '@milkdown/kit/prose/view';
import { Slice, DOMSerializer } from '@milkdown/kit/prose/model';
import { undo, redo, undoDepth, redoDepth } from '@milkdown/kit/prose/history';
import { toggleMark, setBlockType, wrapIn } from '@milkdown/kit/prose/commands';
import { wrapInList } from '@milkdown/kit/prose/schema-list';
import mermaid from 'mermaid';
import katex from 'katex';
import 'katex/contrib/mhchem';

let crepe;
let ready = false;
let suppress = false;
let pending = '';
let requestedReadonly = true;
let diagramId = 0;
let stateTimer;
let lastState = '';
let programmaticContent = null;
let rendered = new Map();
const post = (value) => window.EdgeEverBridge?.postMessage(JSON.stringify(value));
mermaid.initialize({ startOnLoad: false, securityLevel: 'strict', theme: 'neutral', suppressErrorRendering: true });

function emitState() {
  if (!ready) return;
  crepe.editor.action((ctx) => {
    const view = ctx.get(editorViewCtx);
    const { state } = view;
    const { from, to } = state.selection;
    let active = view.domAtPos(from).node;
    if (active.nodeType === Node.TEXT_NODE) active = active.parentElement;
    while (active && active.parentElement !== view.dom) active = active.parentElement;
    Array.from(view.dom.children).forEach((child) => child.classList.toggle('edgeever-active-block', child === active));
    const headings = [];
    state.doc.descendants((node, pos) => {
      if (node.type.name === 'heading') headings.push({ position: pos, level: node.attrs.level, text: node.textContent });
    });
    const message = {
      type: 'selection', from, to,
      selectedText: state.doc.textBetween(from, to, '\n'),
      canUndo: undoDepth(state) > 0,
      canRedo: redoDepth(state) > 0,
      headings,
    };
    const encoded = JSON.stringify(message);
    if (lastState !== encoded) { lastState = encoded; post(message); }
  });
}
function scheduleState() {
  clearTimeout(stateTimer);
  stateTimer = setTimeout(emitState, 60);
}
function normalizeLanguage(language) { return String(language || '').toLowerCase().trim(); }
function diagramSource(node) {
  const language = normalizeLanguage(node.attrs.language);
  if (language === 'mermaid') return node.textContent;
  if (language === 'mindmap') return /^\s*mindmap\b/.test(node.textContent) ? node.textContent : `mindmap\n${node.textContent}`;
  return null;
}
async function diagramElement(source) {
  const element = document.createElement('div');
  element.className = 'edgeever-diagram';
  try {
    let svg = rendered.get(source);
    if (!svg) {
      const output = await mermaid.render(`ee-diagram-${++diagramId}`, source);
      svg = output.svg;
      if (rendered.size > 40) rendered.clear();
      rendered.set(source, svg);
    }
    element.innerHTML = svg;
    element.setAttribute('aria-label', 'Mermaid 图表');
  } catch (error) {
    element.classList.add('edgeever-render-error');
    element.textContent = `图表无法渲染，请检查 Mermaid 语法：${String(error.message || error).slice(0, 180)}`;
  }
  return element;
}
const diagramPlugin = $prose(() => new Plugin({
  props: {
    decorations(state) {
      const decorations = [];
      state.doc.descendants((node, pos) => {
        if (node.type.name !== 'code_block') return;
        const source = diagramSource(node);
        if (!source) return;
        decorations.push(Decoration.widget(pos + node.nodeSize, () => {
          const holder = document.createElement('div');
          holder.className = 'edgeever-diagram-widget';
          holder.contentEditable = 'false';
          holder.textContent = '图表渲染中…';
          diagramElement(source).then((element) => holder.replaceChildren(element));
          return holder;
        }, { key: `diagram-${pos}-${source}`, side: 1 }));
      });
      return DecorationSet.create(state.doc, decorations);
    },
    handleDOMEvents: {
      focus: () => { post({ type: 'focus' }); return false; },
      blur: () => { scheduleState(); return false; },
    },
  },
  view() { return { update: scheduleState }; },
}));

function applyContent(markdown) {
  if (!ready) { pending = markdown; return; }
  const content = String(markdown ?? '');
  // Equality is essential: native echoes must never reset the selection or undo history.
  if (crepe.getMarkdown() === content) return;
  suppress = true;
  try {
    crepe.editor.action((ctx) => {
      const view = ctx.get(editorViewCtx);
      const doc = ctx.get(parserCtx)(content);
      if (!doc) throw new Error('Markdown 解析失败');
      view.dispatch(view.state.tr.replaceWith(0, view.state.doc.content.size, doc.content).setMeta('addToHistory', false));
      programmaticContent = crepe.getMarkdown();
    });
  } catch (error) {
    post({ type: 'error', message: `正文没有被替换：${error.message || error}` });
  } finally { suppress = false; scheduleState(); }
}

function insertMarkdown(view, ctx, markdown, replaceAll = false) {
  const doc = ctx.get(parserCtx)(String(markdown || ''));
  if (!doc) throw new Error('Markdown 解析失败');
  const tr = replaceAll
    ? view.state.tr.replaceWith(0, view.state.doc.content.size, doc.content)
    : view.state.tr.replaceSelection(new Slice(doc.content, 0, 0));
  view.dispatch(tr.scrollIntoView());
}

async function exportDocument(requestId) {
  try {
    const holder = document.createElement('article');
    const tasks = [];
    crepe.editor.action((ctx) => {
      const state = ctx.get(editorViewCtx).state;
      const standard = DOMSerializer.fromSchema(state.schema);
      const serializer = new DOMSerializer({ ...standard.nodes,
        code_block: (node) => ['pre', { 'data-language': node.attrs.language || '' }, ['code', {}, node.textContent]],
      }, standard.marks);
      holder.appendChild(serializer.serializeFragment(state.doc.content));
    });
    holder.querySelectorAll('pre[data-language]').forEach((pre) => {
      const language = normalizeLanguage(pre.dataset.language);
      if (language === 'mermaid' || language === 'mindmap') {
        let source = pre.textContent;
        if (language === 'mindmap' && !/^\s*mindmap\b/.test(source)) source = `mindmap\n${source}`;
        tasks.push(diagramElement(source).then((element) => pre.replaceWith(element)));
      } else if (['latex', 'math', 'tex'].includes(language)) {
        const output = document.createElement('div');
        katex.render(pre.textContent, output, { displayMode: true, throwOnError: false, trust: false });
        pre.replaceWith(output);
      }
    });
    await Promise.all(tasks);
    holder.querySelectorAll('img').forEach((image) => {
      const src = image.getAttribute('src') || '';
      if (!src.startsWith('https://editor.edgeever.local/attachments/') && !src.startsWith('data:')) {
        const notice = document.createElement('span');
        notice.textContent = `[离线导出未包含远程图片：${image.alt || '图片'}]`;
        image.replaceWith(notice);
      }
    });
    holder.querySelectorAll('a').forEach((link) => {
      if (!/^(https?:|mailto:|#)/i.test(link.getAttribute('href') || '')) link.removeAttribute('href');
    });
    post({ type: 'export', requestId, html: holder.innerHTML });
  } catch (error) { post({ type: 'error', message: `导出失败：${error.message || error}` }); }
}

function dispatch(command) {
  if (!ready) { post({ type: 'error', message: '编辑器还在加载，请稍后重试' }); return; }
  if (command.name === 'export') { exportDocument(command.requestId); return; }
  try {
    crepe.editor.action((ctx) => {
      const view = ctx.get(editorViewCtx);
      const { state } = view;
      const schema = state.schema;
      const run = (action) => {
        if (!action || !action(state, view.dispatch, view)) throw new Error('当前选区不适用此操作');
      };
      if (command.name === 'scrollToHeading') {
        const pos = Math.min(Math.max(Number(command.position) + 1, 0), state.doc.content.size);
        view.dispatch(state.tr.setSelection(TextSelection.near(state.doc.resolve(pos))).scrollIntoView());
        return;
      }
      if (command.name === 'focus') { view.focus(); return; }
      if (requestedReadonly) throw new Error('请先进入编辑模式');
      switch (command.name) {
        case 'undo': run(undo); break;
        case 'redo': run(redo); break;
        case 'insertMarkdown': insertMarkdown(view, ctx, command.markdown); break;
        case 'replaceAll': insertMarkdown(view, ctx, command.markdown, true); break;
        case 'insertText': view.dispatch(state.tr.insertText(String(command.text || '')).scrollIntoView()); break;
        case 'select': {
          const max = state.doc.content.size;
          view.dispatch(state.tr.setSelection(TextSelection.create(state.doc, Math.min(command.from, max), Math.min(command.to, max))));
          break;
        }
        case 'heading': run(setBlockType(schema.nodes.heading, { level: Number(command.level || 1) })); break;
        case 'paragraph': run(setBlockType(schema.nodes.paragraph)); break;
        case 'quote': run(wrapIn(schema.nodes.blockquote)); break;
        case 'bullet': run(wrapInList(schema.nodes.bullet_list)); break;
        case 'ordered': run(wrapInList(schema.nodes.ordered_list)); break;
        case 'bold': run(toggleMark(schema.marks.strong)); break;
        case 'italic': run(toggleMark(schema.marks.emphasis)); break;
        case 'strike': run(toggleMark(schema.marks.strike_through)); break;
        case 'inlineCode': run(toggleMark(schema.marks.inlineCode || schema.marks.inline_code)); break;
        case 'link': {
          const href = String(command.href || '');
          if (!/^(https?:\/\/|mailto:)/i.test(href)) throw new Error('链接仅支持 http、https 或 mailto');
          if (state.selection.empty) insertMarkdown(view, ctx, `[${command.label || '链接'}](${href})`);
          else run(toggleMark(schema.marks.link, { href }));
          break;
        }
        default: throw new Error(`当前离线编辑器暂不支持：${command.name}`);
      }
      view.focus();
    });
    scheduleState();
  } catch (error) { post({ type: 'error', message: String(error.message || error) }); }
}

window.EditorBridge = {
  setContent: applyContent,
  getMarkdown: () => ready ? crepe.getMarkdown() : pending,
  isReady: () => ready,
  dispatch,
  setReadOnly(value) { requestedReadonly = !!value; if (ready) crepe.setReadonly(requestedReadonly); },
  configure(options = {}) {
    document.documentElement.dataset.theme = options.dark ? 'dark' : 'light';
    document.documentElement.style.setProperty('--edgeever-font-size', `${Math.max(12, Math.min(options.fontSize || 17, 30))}px`);
    document.documentElement.style.setProperty('--edgeever-line-height', String(Math.max(1.2, Math.min(options.lineHeight || 1.65, 2.5))));
    document.body.classList.toggle('edgeever-focus', !!options.focus);
  },
};

async function mount() {
  crepe = new Crepe({
    root: document.getElementById('editor'), defaultValue: '',
    features: { [Crepe.Feature.ImageBlock]: true, [Crepe.Feature.Toolbar]: false, [Crepe.Feature.BlockEdit]: false },
  });
  crepe.editor.use(diagramPlugin);
  crepe.on((listener) => {
    listener.markdownUpdated((_ctx, markdown, previous) => {
      if (!suppress && markdown !== previous) post({ type: 'change', markdown });
      scheduleState();
    });
    listener.selectionUpdated(scheduleState);
  });
  await crepe.create();
  ready = true;
  crepe.setReadonly(requestedReadonly);
  if (pending) applyContent(pending);
  post({ type: 'ready', protocol: 2, capabilities: ['markdown', 'selection', 'history', 'math', 'chemistry', 'mermaid', 'mindmap', 'table', 'task', 'offline-export'] });
  emitState();
}
mount().catch((error) => post({ type: 'error', message: `编辑器初始化失败：${error.message || error}。可切换源码继续编辑。` }));
