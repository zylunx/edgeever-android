# 编辑器构建（Milkdown / Crepe）

Android 端不直接引用 npm 包，而是把编辑器预先打包成静态资源放进
`app/src/main/assets/editor/`，由 WebView 以 `file:///android_asset/editor/index.html` 加载。

## 重新构建

```bash
cd editor
npm ci
npm run build
# 产物在 dist/：main.js、main.css、fonts/
cp dist/main.js   ../app/src/main/assets/editor/editor.js
cp dist/main.css  ../app/src/main/assets/editor/editor.css
rm -rf ../app/src/main/assets/editor/fonts
cp -r dist/fonts  ../app/src/main/assets/editor/
```

## 桥接协议

| 方向 | 名称 | 载荷 |
| --- | --- | --- |
| JS → 原生 | `window.EdgeEverBridge.postMessage(json)` | `{"type":"ready"}` / `{"type":"change","markdown":"..."}` |
| 原生 → JS | `window.EditorBridge.setContent(markdown)` | 纯 Markdown 文本 |

`setContent` 期间内部会置 `suppress`，避免把“程序推入的内容”当成用户编辑再回传。
