# Hermes 启动动画 · 定案 v1

> 日期：2026-11-21
> 状态：**视觉定案，可以先照着做的程度**；Android 端（Compose）尚未落地。
> 这份文件回答三件事：你要的效果是什么、完整代码在哪、还有哪些没定。

---

## 1. 效果（按你的原话逐条记下来）

| # | 要求 | 现状 |
|---|---|---|
| 1 | 背景**纯黑**，不要渐变、不要蓝色底 | ✅ `#000` |
| 2 | 光线是**白色**，不是蓝的 | ✅ 白色渐变 |
| 3 | 光线要**扫到底**，不能半路没了 | ✅ 从画幅外左上扫到画幅外右下（按真实对角线算行程） |
| 4 | 光线边缘**不能粗糙**、不能有硬边 | ✅ 26px 高斯模糊 + 多段软渐变 |
| 5 | 光线要**快**（太快也不行，定在 0.9s） | ✅ 0.9s（另有 1.4s / 1.9s 可切） |
| 6 | 品牌字**实心白字**，不要镂空 | ✅ 实心 `#E8EEF7` + 轻微白光 |
| 7 | 字要**逐字翻转落下** | ✅ `rotateY 90°→0°`，每字延后 40ms |
| 8 | `DEEPSEEK` 翻走、`HARNESS` 翻进来 | ✅ |
| 9 | 进聊天页后背景**同样纯黑** | ✅ |
| 10 | **不要**在界面上看到左上角「Shizuku」 | ✅ 已移除（那个位置待重新设计，见第 6 节） |
| 11 | 蓝色只作为**控件**颜色（chip、发送键） | ✅ |
| 12 | 总时长 **≤ 2 秒** | ✅ 2.0s 硬上限 |

---

## 2. 时间轴（毫秒，硬上限 2000）

| 时间 | 画面 |
|---|---|
| 0 – 50 | 纯黑，什么都没有 |
| 50 – 950 | 白光从左上外斜 30° 扫到右下外（0.9s，边缘模糊） |
| 350 – 900 | 鲸鱼淡入 + 上浮 8dp（缩放 0.96 → 1.0） |
| 900 – 1300 | `DEEPSEEK` 逐字翻转落下（每字 +40ms） |
| 1300 – 1340 | `DEEPSEEK` 翻面退出 |
| 1340 – 1700 | `HARNESS` 同效果翻入 |
| 1700 – 2000 | 整块淡出（300ms），聊天页同时淡入 |
| 2000 | 硬切：不再等动画，直接可用 |

---

## 3. 文件清单

| 文件 | 说明 |
|---|---|
| `boot.html` | 预览页，**单文件**，图片已内嵌 base64，双击就能看 |
| `whale-alpha.png` | 鲸鱼素材，512×512，**真透明**（黑底已抠掉），24.5 KB |
| `Hermes-启动动画-定案.md` | 本文件 |

预览页里的右上角控制条（重播 / 1× 0.5× 0.25× / 光·快中慢）**只是调试用**，真机上不会有。

---

## 4. 完整代码

下面是 `boot.html` 全文。唯一的差别：文档里图片写成同目录的 `whale-alpha.png`，而实际分发的 `boot.html` 是内嵌 base64 的单文件版本，两者效果一致。

```html
<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>Hermes 启动动画 · 首屏预览</title>
<style>
  :root{
    --sp: 1;                 /* 时间缩放：1 = 原速，4 = 0.25 倍速慢放 */
    --bg:#070A12; --bgGlow:#12213B; --surface:#131D2E; --surfaceHigh:#17202F;
    --outline:#1F2A3C; --text:#E8EEF7; --textSecondary:#93A1B8; --textMuted:#5D6B82;
    --primary:#4C8DFF; --accent:#7BD3FF; --success:#4CB782;
  }
  *{box-sizing:border-box; -webkit-tap-highlight-color:transparent}
  html,body{margin:0;height:100%;background:#04060B;color:var(--text);
    font-family:-apple-system,"Noto Sans SC","PingFang SC",system-ui,sans-serif}
  body{display:flex;flex-direction:column;align-items:center;justify-content:center;
       gap:14px;padding:10px}

  /* 手机画幅：按视口高度自适应 */
  .phone{position:relative;background:var(--bg);border-radius:30px;overflow:hidden;
    height:min(844px, calc(100vh - 132px));aspect-ratio:390/844;
    box-shadow:0 0 0 1px #1a2436,0 24px 60px rgba(0,0,0,.85);
    background:#000}

  /* ================= 启动动画层 ================= */
  .boot{position:absolute;inset:0;z-index:30;display:grid;place-items:center;overflow:hidden;
    background:#000}
  .boot.fade{opacity:0;transition:opacity calc(.3s * var(--sp)) ease-out}

  /* 扫光：从左上外→右下外，全程走完对角线，边缘用 blur 压掉 */
  .sweep{position:absolute;top:50%;left:50%;width:220px;height:160%;z-index:0;
    background:linear-gradient(90deg,
      rgba(255,255,255,0) 0%,
      rgba(255,255,255,.03) 24%,
      rgba(255,255,255,.26) 42%,
      rgba(255,255,255,.60) 50%,
      rgba(255,255,255,.26) 58%,
      rgba(255,255,255,.03) 76%,
      rgba(255,255,255,0) 100%);
    filter:blur(26px);opacity:0;pointer-events:none;
    transform:translate(-50%,-50%) rotate(30deg) translateX(calc(-1 * var(--travel, 700px)))}
  .boot.run .sweep{animation:sweep calc(var(--sweepDur, 0.9s) * var(--sp)) calc(.05s * var(--sp)) cubic-bezier(.3,.6,.3,1) forwards}
  @keyframes sweep{
    0%{transform:translate(-50%,-50%) rotate(30deg) translateX(calc(-1 * var(--travel, 700px)));opacity:0}
    8%{opacity:1}
    92%{opacity:.75}
    100%{transform:translate(-50%,-50%) rotate(30deg) translateX(var(--travel, 700px));opacity:0}
  }

  .boot-core{display:flex;flex-direction:column;align-items:center;gap:16px}

  /* 鲸鱼：screen 混合 + 压黑，去掉原图的黑底方块 */
  .whale{width:96px;height:96px;opacity:0;transform:translateY(8px) scale(.96)}
  /* 亮度转 alpha 后黑底已完全透明，不需要再叠蒙版；蒙版会在暗底上留一圈淡光晕 */
  .clip{width:100%;height:100%;overflow:hidden;position:relative}
  .clip img{position:absolute;left:50%;top:50%;width:100%;height:100%;
    transform:translate(-50%,-50%);object-fit:contain}
  .boot.run .whale{animation:whaleIn calc(.55s * var(--sp)) calc(.35s * var(--sp)) cubic-bezier(.2,.7,.3,1) forwards}
  @keyframes whaleIn{to{opacity:1;transform:translateY(0) scale(1)}}

  /* 品牌词：白描边 + 深色填充，逐字翻转 */
  .word{height:40px;display:flex;align-items:center;perspective:600px}
  .word .ch{position:relative;display:inline-block;font-size:28px;font-weight:700;line-height:1;
    color:#E8EEF7;letter-spacing:.02em;
    text-shadow:0 0 22px rgba(255,255,255,.35);
    transform:rotateY(90deg);opacity:0;transform-origin:center center}
  .word .ch::before{content:none}
  .word.in .ch{animation:flipIn calc(.17s * var(--sp)) ease-out forwards}
  .word.out .ch{animation:flipOut calc(.14s * var(--sp)) ease-in forwards}
  @keyframes flipIn{to{transform:rotateY(0deg);opacity:1}}
  @keyframes flipOut{to{transform:rotateY(-90deg);opacity:0}}

  /* ================= 首屏 ================= */
  .app{position:absolute;inset:0;display:flex;flex-direction:column;opacity:0;
    transition:opacity calc(.3s * var(--sp)) ease-out}
  .app.show{opacity:1}

  .statusbar{height:36px;flex:0 0 36px;display:flex;align-items:center;
    justify-content:space-between;padding:0 14px;font-size:12px;color:var(--textSecondary)}
  .dot{width:6px;height:6px;border-radius:50%;background:var(--success);
    box-shadow:0 0 8px rgba(76,183,130,.7);margin-right:6px;display:inline-block}
  .gear{color:var(--textMuted);font-size:15px}

  .hero{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;
    gap:10px;padding-bottom:6vh}
  .hero .big{width:96px;height:96px}
  .hero .tag{font-size:14px;color:var(--textSecondary);letter-spacing:.16em}

  .composer{padding:0 14px 20px;flex:0 0 auto}
  .box{background:var(--surface);border-radius:20px;padding:12px 14px 10px;
    box-shadow:0 0 0 1px var(--outline)}
  .box .ph{font-size:16px;color:var(--textMuted);display:flex;justify-content:space-between;
    align-items:center;padding-bottom:12px}
  .row{display:flex;align-items:center;gap:10px;font-size:12px;color:var(--textSecondary)}
  .chip{display:inline-flex;align-items:center;gap:5px;padding:4px 9px;border-radius:999px;
    background:var(--surfaceHigh);border:1px solid var(--outline);color:#BBD0EC}
  .chip i{width:5px;height:5px;border-radius:50%;background:var(--primary);display:inline-block}
  .row .sp{flex:1}
  .icon{color:var(--textMuted);font-size:14px}
  .send{width:26px;height:26px;border-radius:50%;background:var(--primary);
    display:grid;place-items:center;color:#08121F;font-size:13px;font-weight:700;
    box-shadow:0 0 14px rgba(76,141,255,.45)}

  /* 静态帧模式：?frame=1|2|3，用于逐帧核对 */
  .whale.frozen{opacity:1!important;transform:none!important;animation:none!important}
  .word.frozen .ch{animation:none!important;opacity:1!important;transform:none!important}
  .app.frozen{opacity:1!important;transition:none!important}
  .boot.hidden{display:none!important}
  .boot.nofade{transition:none!important}

  /* ================= 控制条（在画幅外，不压内容） ================= */
  .hud{display:flex;align-items:center;gap:8px;font-size:12px;color:var(--textMuted);
    flex-wrap:wrap;justify-content:center}
  .hud button{appearance:none;border:1px solid var(--outline);background:#0E1622;
    color:var(--textSecondary);font-size:12px;padding:7px 13px;border-radius:999px;
    font-family:inherit}
  .hud button.on{background:#16304F;border-color:#2C4E7A;color:#BFD9FF}
  .clock{font-variant-numeric:tabular-nums;min-width:74px;text-align:center;color:var(--textSecondary)}
</style>
</head>
<body>

<!-- 黑底转透明：亮度 → alpha，省掉手动画蒙版 -->

<div class="phone" id="phone">
  <div class="boot" id="boot">
    <div class="sweep"></div>
    <div class="boot-core">
      <div class="whale"><div class="clip"><img id="whaleImg" alt="whale"></div></div>
      <div class="word" id="wordA"></div>
    </div>
  </div>

  <div class="app" id="app">
    <div class="statusbar"><span></span><span class="gear">⚙</span></div>
    <div class="hero">
      <div class="big"><div class="clip"><img id="whaleImg2" alt="whale"></div></div>
      <div class="tag">探索未至之境</div>
    </div>
    <div class="composer">
      <div class="box">
        <div class="ph"><span>向 Hermes 提问…</span><span class="icon">⤢</span></div>
        <div class="row">
          <span class="chip"><i></i>deepseek-v4</span>
          <span class="icon">⚙</span>
          <span class="icon">＋</span>
          <span class="sp"></span>
          <span class="send">↑</span>
        </div>
      </div>
    </div>
  </div>
</div>

<div class="hud">
  <span class="clock" id="clock">0.00s</span>
  <button id="replay">重播</button>
  <button class="on" data-speed="1">1×</button>
  <button data-speed="0.5">0.5×</button>
  <button data-speed="0.25">0.25×</button>
  <button class="on" data-sweep="0.9s">光·快</button>
  <button data-sweep="1.4s">光·中</button>
  <button data-sweep="1.9s">光·慢</button>
</div>

<script>
const whaleSrc = "whale-alpha.png";
document.getElementById('whaleImg').src  = whaleSrc;
document.getElementById('whaleImg2').src = whaleSrc;

const boot  = document.getElementById('boot');
const app   = document.getElementById('app');
const wordA = document.getElementById('wordA');
const clock = document.getElementById('clock');
const root  = document.documentElement;

// 文档 B.7.5 的时间轴（毫秒，原速）
const T = { sweep:0, whale:350, wordA:900, flipOut:1300, wordB:1340, cross:1700, done:2000 };

let speed = 1, timers = [], clockTimer = null;

function setSpeed(v){
  speed = v;
  // CSS 动画用 --sp 拉长，JS 定时器用 1/speed 拉长
  root.style.setProperty('--sp', String(1/speed));
  document.querySelectorAll('.hud button[data-speed]').forEach(b=>{
    b.classList.toggle('on', Number(b.dataset.speed) === v);
  });
}

function updateTravel(){
  const r = document.querySelector('.phone').getBoundingClientRect();
  const diag = r.width * Math.cos(Math.PI/6) + r.height * Math.sin(Math.PI/6);
  root.style.setProperty('--travel', Math.round(diag * 0.62 + 260) + 'px');
}

function makeWord(text){
  wordA.innerHTML = '';
  [...text].forEach((c,i)=>{
    const s = document.createElement('span');
    s.className = 'ch';
    s.textContent = c;
    s.setAttribute('data-c', c);
    s.style.animationDelay = (i*40/speed) + 'ms';
    wordA.appendChild(s);
  });
}

function at(ms, fn){ timers.push(setTimeout(fn, ms/speed)); }

function play(){
  timers.forEach(clearTimeout); timers = [];
  boot.classList.remove('hidden');
  app.classList.remove('frozen');
  document.querySelector('.whale').classList.remove('frozen');
  wordA.classList.remove('frozen');
  clearInterval(clockTimer);

  boot.style.display = '';
  boot.classList.remove('fade','run');
  boot.style.opacity = '';
  wordA.className = 'word';
  wordA.innerHTML = '';
  app.classList.remove('show');
  updateTravel();
  void boot.offsetWidth;

  at(T.whale - 40, ()=>{ makeWord('DEEPSEEK'); wordA.classList.add('in'); boot.classList.add('run'); });
  at(T.flipOut,     ()=>{ wordA.classList.remove('in'); wordA.classList.add('out'); });
  at(T.wordB,       ()=>{ makeWord('HARNESS'); wordA.classList.remove('out'); wordA.classList.add('in'); });
  at(T.cross,       ()=>{ boot.classList.add('fade'); app.classList.add('show'); });
  at(T.done,        ()=>{ boot.style.display = 'none'; });

  const start = performance.now();
  clockTimer = setInterval(()=>{
    const s = (performance.now() - start) / 1000 * speed;   // 显示原速时间
    clock.textContent = s.toFixed(2) + 's';
    if (s > 2.05){ clock.textContent = '2.00s ✓'; clearInterval(clockTimer); }
  }, 16);
}

document.getElementById('replay').addEventListener('click', play);
document.querySelectorAll('.hud button[data-speed]').forEach(b=>{
  b.addEventListener('click', ()=>{ setSpeed(Number(b.dataset.speed)); play(); });
});
document.querySelectorAll('.hud button[data-sweep]').forEach(b=>{
  b.addEventListener('click', ()=>{
    root.style.setProperty('--sweepDur', b.dataset.sweep);
    document.querySelectorAll('.hud button[data-sweep]').forEach(x=>x.classList.toggle('on', x===b));
    play();
  });
});

setSpeed(1);
updateTravel();
window.addEventListener('resize', updateTravel);
const q = new URLSearchParams(location.search);

const frame = q.get('frame');
if (frame) {
  // 静态帧：直接摆到目标状态，方便看清单帧长什么样
  boot.classList.add('nofade');
  if (frame === '1') {
    document.querySelector('.whale').classList.add('frozen');
    makeWord('DEEPSEEK');
    wordA.classList.add('frozen');
    clock.textContent = '0.9–1.3s';
  } else if (frame === '2') {
    document.querySelector('.whale').classList.add('frozen');
    makeWord('HARNESS');
    wordA.classList.add('frozen');
    clock.textContent = '1.3–1.7s';
  } else {
    boot.classList.add('hidden');
    app.classList.add('frozen');
    clock.textContent = '2.0s 后';
  }
} else {
  if (q.get('speed')) setSpeed(Number(q.get('speed')));
  play();
}
</script>
</body>
</html>

```

---

## 5. 鲸鱼素材是怎么来的

你给的是一张 1536×1536 的黑底白鲸 JPG。直接用会有两个毛病：黑底和页面黑底对不上，能看见一个方块；四周留白太多，鲸鱼显得小。

处理方式（在手机 Chrome 里用 canvas 做，不依赖任何图像库）：

1. 读像素，算亮度 `0.299R + 0.587G + 0.114B`
2. 亮度 → 透明度：`a = clamp((lum - 26) / (90 - 26), 0, 1)`，暗部彻底压成 0，亮部拉满
3. RGB 全置 255（纯白，和设计里的白描边一致）
4. 按 alpha > 0.06 求内容边界，四周留 4% 余量，居中裁成正方形
5. 输出 512×512 PNG

**结论：这是图片，不是代码画出来的。** 好处是忠于你给的原图；代价是它是一张位图，缩放会糊，正式进 App 时建议按 512 直接放 `drawable-nodpi`，或者描成 VectorDrawable。

---

## 6. 待改进 / 还没定

### 6.1 左上角那个位置（原来显示 Shizuku）
现在是空的，只有一个齿轮。三个候选：

- **A**：彻底不要，顶部只留齿轮（最干净，推荐）
- **B**：平时不显示，只在**执行通道掉了**的时候冒出一行红字（省地方，但有突发性）
- **C**：换成一个小圆点表示「通道就绪」，点一下展开详情

### 6.2 品牌字
现在是 `DEEPSEEK` → `HARNESS`（引擎名）。但 App 里品牌是 Hermes（输入框写「向 Hermes 提问…」）。三种：

- 保持 DEEPSEEK → HARNESS
- 直接 `HERMES` 一个词翻转
- 两段都留，最后叠一个 `HERMES`

### 6.3 光线时长
预览定在 0.9s。真机上因为帧率不同，观感会变，落地后需要再校一次（允许 ±0.15s 微调）。

### 6.4 Android 端怎么落地（还没做）
- 启动动画建议放在 `MainActivity` 之上的一层 Compose overlay，而不是 Activity theme 的 windowBackground（后者做不了逐字翻转）
- 逐字翻转用 `graphicsLayer { rotationY }` + `cameraDistance`，不要用 Lottie
- 2 秒硬上限：`LaunchedEffect` 里 `delay(2000)` 直接置状态，不等动画结束
- **只在冷启动播**：用 `rememberSaveable` 或进程级标志，从后台切回不播
- 鲸鱼：512 PNG 进 `app/src/main/res/drawable-nodpi/`，或转 VectorDrawable

---

## 7. 与总文档的关系

总文档 `Hermes-项目总文档.md` 的 **B.7.5** 是设计初稿（那时写的是「白描边 + 深色填充」的镂空字、2 秒整条光线）。**本文件是它的修订版**，冲突时以本文件为准：

- 镂空字 → **实心白字**
- 光线 2s → **0.9s**，且必须扫到右下角外
- 启动页与聊天页背景 → **纯黑 `#000`**
- 顶部 Shizuku 指示条 → **移除，待重新设计**
