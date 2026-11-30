import { Crepe } from '@milkdown/crepe';
import '@milkdown/crepe/theme/common/style.css';
import '@milkdown/crepe/theme/frame.css';
import { editorViewCtx, parserCtx } from '@milkdown/kit/core';

let crepe = null;
let suppress = false;
let pending = null;

function post(msg) {
  if (window.EdgeEverBridge && window.EdgeEverBridge.postMessage) {
    window.EdgeEverBridge.postMessage(JSON.stringify(msg));
  }
}

// 用 ProseMirror 事务替换整篇文档；期间抑制 change 回调，避免"推送内容"被当成用户编辑回传。
async function applyContent(markdown) {
  if (!crepe) return;
  suppress = true;
  try {
    await crepe.editor.action((ctx) => {
      const view = ctx.get(editorViewCtx);
      const parser = ctx.get(parserCtx);
      const doc = parser(markdown || '');
      const tr = view.state.tr.replaceWith(0, view.state.doc.content.size, doc.content);
      view.dispatch(tr);
    });
  } catch (e) {
    // 解析失败时保持原内容，不回传，避免把正文清空
  } finally {
    suppress = false;
  }
}

window.EditorBridge = {
  setContent(markdown) {
    if (!crepe) { pending = markdown; return; }
    applyContent(markdown);
  },
  getMarkdown() { return crepe ? crepe.getMarkdown() : ''; },
  isReady() { return !!crepe; },
};

async function mount(markdown) {
  const root = document.getElementById('editor');
  crepe = new Crepe({ root, defaultValue: markdown || '' });
  crepe.on((listener) => {
    listener.markdownUpdated((_ctx, md, prev) => {
      if (suppress || md === prev) return;
      post({ type: 'change', markdown: md });
    });
  });
  await crepe.create();
  if (pending !== null) { await applyContent(pending); pending = null; }
  post({ type: 'ready' });
}

mount('');
