/* Циферблаты экрана блокировки: общий код для редактора (index.html) и самого экрана (lock.html).
   Размеры в единицах --u (1/100 ширины) — циферблат одинаково выглядит и в маленьком превью, и на весь экран. */
(function () {
  const FACES = [
    ["harmony", "Гармония"],
    ["big", "Крупный"],
    ["dot", "Точки"],
    ["analog", "Стрелки"],
    ["mini", "Мини"],
    ["vert", "Столбик"]
  ];
  const LKD = { face: "harmony", color: "#ffffff", acc: "#0A59F7", size: 100, pos: "top", date: true, batt: true, notif: true, sec: true, bold: false, scrim: 25 };
  const esc = s => String(s).replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const p2 = n => String(n).padStart(2, "0");

  const CSS = `
.face{position:absolute;top:0;right:0;bottom:0;left:0;overflow:hidden;font-family:"HarmonyOS Sans","HONOR Sans","Huawei Sans",system-ui,"Roboto",sans-serif;text-shadow:0 1px 10px rgba(0,0,0,.28)}
.face .fw{position:absolute;left:calc(var(--u)*8);right:calc(var(--u)*8)}
.face .fw.top{top:calc(var(--u)*24)}.face .fw.center{top:50%;transform:translateY(-55%)}
.face .c{text-align:center}
.face .t{line-height:.92;letter-spacing:calc(var(--u)*-.5);font-variant-numeric:tabular-nums}
.face .d{font-size:calc(var(--u)*4.4);margin-top:calc(var(--u)*2.6);opacity:.9}
.face .inf{display:flex;gap:calc(var(--u)*4);font-size:calc(var(--u)*3.6);opacity:.85;margin-top:calc(var(--u)*3)}
.face .c .inf{justify-content:center}
.face .inf span{display:inline-flex;align-items:center;gap:calc(var(--u)*1.2)}
.face .inf svg{width:calc(var(--u)*3.8);height:calc(var(--u)*3.8);fill:none;stroke:currentColor;stroke-width:2}
.face .dotf{font-family:Doto,monospace;font-weight:900}
.face .an{display:block;margin:0 auto}
.face .vt{display:flex;flex-direction:column;line-height:.82}
.face .mini{display:flex;align-items:baseline;gap:calc(var(--u)*3)}
`;

  function info(lk, inf, centered) {
    const parts = [];
    if (lk.batt && inf.batt != null) parts.push(`<span><svg viewBox="0 0 24 24"><rect x="3" y="7" width="16" height="10" rx="2"/><path d="M21 11v2"/></svg>${esc(inf.batt)}%</span>`);
    if (lk.notif && inf.notif) parts.push(`<span><svg viewBox="0 0 24 24"><path d="M6 16V11a6 6 0 0 1 12 0v5l2 2H4z"/><path d="M10 20a2 2 0 0 0 4 0"/></svg>${esc(inf.notif)}</span>`);
    return parts.length ? `<div class="inf">${parts.join("")}</div>` : "";
  }

  function analog(lk, d) {
    const h = d.getHours() % 12, m = d.getMinutes(), s = d.getSeconds();
    let ticks = "";
    for (let i = 0; i < 60; i++) {
      const big = i % 5 === 0, a = i * 6 * Math.PI / 180, r1 = big ? 84 : 89, r2 = 94;
      ticks += `<line x1="${100 + r1 * Math.sin(a)}" y1="${100 - r1 * Math.cos(a)}" x2="${100 + r2 * Math.sin(a)}" y2="${100 - r2 * Math.cos(a)}" stroke="${lk.color}" stroke-opacity="${big ? 1 : .45}" stroke-width="${big ? 3 : 1.2}" stroke-linecap="round"/>`;
    }
    const hand = (deg, len, w, col) => `<line x1="100" y1="100" x2="100" y2="${100 - len}" stroke="${col}" stroke-width="${w}" stroke-linecap="round" transform="rotate(${deg} 100 100)"/>`;
    return `<svg class="an" viewBox="0 0 200 200" style="width:calc(var(--u)*${66 * lk.size / 100})">${ticks}
      ${hand((h + m / 60) * 30, 50, 6, lk.color)}${hand((m + s / 60) * 6, 74, 4, lk.color)}
      ${lk.sec ? hand(s * 6, 82, 1.6, lk.acc) : ""}<circle cx="100" cy="100" r="5" fill="${lk.acc}"/></svg>`;
  }

  function render(lk, d, inf, width) {
    lk = Object.assign({}, LKD, lk || {});
    const hx = /^#[0-9a-f]{6}$/i;
    if (!hx.test(lk.color)) lk.color = LKD.color;
    if (!hx.test(lk.acc)) lk.acc = LKD.acc;
    lk.size = Math.max(50, Math.min(160, +lk.size || 100));
    inf = inf || {};
    const k = lk.size / 100, H = p2(d.getHours()), M = p2(d.getMinutes()), w = lk.bold ? 700 : 200;
    const date = d.toLocaleDateString("ru-RU", { weekday: "short", day: "numeric", month: "long" });
    const dt = lk.date ? `<div class="d">${esc(date)}</div>` : "";
    let body, cls = "fw " + (lk.pos === "center" ? "center" : "top");
    switch (lk.face) {
      case "big":
        body = `<div class="t" style="font-size:calc(var(--u)*${30 * k});font-weight:${lk.bold ? 800 : 600}">${H}<span style="color:${lk.acc}">:</span>${M}</div>${dt}${info(lk, inf)}`;
        break;
      case "dot":
        cls += " c";
        body = `<div class="t dotf" style="font-size:calc(var(--u)*${27 * k})">${H}<span style="color:${lk.acc}">:</span>${M}</div>${dt}${info(lk, inf)}`;
        break;
      case "analog":
        cls += " c";
        body = analog(lk, d) + dt + info(lk, inf);
        break;
      case "mini":
        body = `<div class="mini"><div class="t" style="font-size:calc(var(--u)*${15 * k});font-weight:${w}">${H}:${M}</div></div>${dt}${info(lk, inf)}`;
        break;
      case "vert":
        body = `<div class="t vt" style="font-size:calc(var(--u)*${40 * k});font-weight:${lk.bold ? 800 : 300}"><span>${H}</span><span style="color:${lk.acc}">${M}</span></div>${dt}${info(lk, inf)}`;
        break;
      default:
        cls += " c";
        body = `<div class="t" style="font-size:calc(var(--u)*${25 * k});font-weight:${w}">${H}:${M}</div>${dt}${info(lk, inf)}`;
    }
    return `<div class="face" style="color:${lk.color};--u:${((width || 360) / 100).toFixed(3)}px"><div class="${cls}">${body}</div></div>`;
  }

  window.FACES = FACES;
  window.LKD = LKD;
  window.renderFace = render;
  if (!document.getElementById("face-css")) {
    const st = document.createElement("style");
    st.id = "face-css";
    st.textContent = CSS;
    document.head.appendChild(st);
  }
})();
