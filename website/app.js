(() => {
  // 1. Auto-detect visitor OS and highlight the matching download card
  const ua = navigator.userAgent || "";
  const isAndroid = /Android/i.test(ua);
  const isWindows = /Windows/i.test(ua);

  const cardAndroid = document.getElementById("cardAndroid");
  const cardWindows = document.getElementById("cardWindows");
  const recAndroid = document.getElementById("recAndroid");
  const recWindows = document.getElementById("recWindows");
  const grid = document.getElementById("downloadGrid");

  if (isAndroid && cardAndroid && recAndroid) {
    cardAndroid.classList.add("is-recommended");
    recAndroid.hidden = false;
  } else if (isWindows && cardWindows && recWindows) {
    cardWindows.classList.add("is-recommended");
    recWindows.hidden = false;
    if (grid && cardAndroid) {
      grid.insertBefore(cardWindows, cardAndroid);
    }
  } else if (cardAndroid) {
    cardAndroid.classList.add("is-recommended");
  }

  // 2. Scroll View animations (IntersectionObserver + top scroll progress bar)
  const revealEls = document.querySelectorAll("[data-reveal]");
  if ("IntersectionObserver" in window) {
    const observer = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            const el = entry.target;
            const delay = Number(el.getAttribute("data-delay") || 0);
            el.style.transitionDelay = `${delay}ms`;
            el.classList.add("is-visible");
            observer.unobserve(el);
          }
        });
      },
      { threshold: 0.14, rootMargin: "0px 0px -32px 0px" }
    );
    revealEls.forEach((el) => observer.observe(el));
  } else {
    revealEls.forEach((el) => el.classList.add("is-visible"));
  }

  const progressBar = document.getElementById("scrollProgress");
  if (progressBar) {
    const updateScroll = () => {
      const docHeight = document.documentElement.scrollHeight - window.innerHeight;
      const ratio = docHeight > 0 ? Math.min(1, Math.max(0, window.scrollY / docHeight)) : 0;
      progressBar.style.width = `${(ratio * 100).toFixed(2)}%`;
    };
    window.addEventListener("scroll", updateScroll, { passive: true });
    updateScroll();
  }

  // 3. Crisp 3D Elliptical Portal Preview (fixed text alignment & clean badge layout)
  const canvas = document.getElementById("portalCanvas");
  if (!canvas) return;
  const ctx = canvas.getContext("2d");
  if (!ctx) return;

  const dpr = Math.min(window.devicePixelRatio || 1, 2);
  const logicalW = 560;
  const logicalH = 260;
  canvas.width = logicalW * dpr;
  canvas.height = logicalH * dpr;
  ctx.scale(dpr, dpr);

  const sparks = Array.from({ length: 44 }, (_, i) => ({
    phase: (i / 44) * Math.PI * 2,
    speed: 0.72 + ((i * 37) % 100) / 110,
    len: 7 + ((i * 53) % 13),
    hot: i % 4 === 0,
  }));

  function easeInOutCubic(t) {
    return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
  }

  function easeOutCubic(t) {
    return 1 - Math.pow(1 - t, 3);
  }

  function drawFilePill(cx, cardY, alpha) {
    const cw = 118;
    const ch = 34;
    const x = cx - cw / 2;
    const y = cardY - ch / 2;

    ctx.save();
    ctx.globalAlpha = alpha;

    // Pill container
    ctx.fillStyle = "#2C2C2E";
    ctx.strokeStyle = "rgba(255, 255, 255, 0.18)";
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.roundRect(x, y, cw, ch, 9);
    ctx.fill();
    ctx.stroke();

    // Clean amber file icon on the left
    const iconX = x + 9;
    const iconY = cardY - 8;
    ctx.fillStyle = "rgba(255, 159, 10, 0.18)";
    ctx.beginPath();
    ctx.roundRect(iconX, iconY, 16, 16, 4);
    ctx.fill();

    ctx.fillStyle = "#FF9F0A";
    ctx.beginPath();
    ctx.roundRect(iconX + 4, iconY + 3, 8, 10, 1.5);
    ctx.fill();

    // Crisp left-aligned file name beside the icon (never overlapping!)
    ctx.fillStyle = "#F5F5F7";
    ctx.font = "500 11.5px -apple-system, BlinkMacSystemFont, 'Inter', sans-serif";
    ctx.textAlign = "left";
    ctx.textBaseline = "middle";
    ctx.fillText("Cours_TP.pdf", iconX + 23, cardY + 0.5);

    ctx.restore();
  }

  function drawPortal(cx, cy, rx, ry, t, isSending) {
    const dir = isSending ? 1 : -1;

    // Spatial dark interior
    ctx.save();
    ctx.beginPath();
    ctx.ellipse(cx, cy, rx, ry, 0, 0, Math.PI * 2);
    ctx.fillStyle = "#08080b";
    ctx.fill();
    ctx.clip();

    // Receding depth rings
    for (let i = 0; i < 4; i++) {
      const raw = (t * 0.45 + i / 4) % 1;
      const depth = isSending ? raw : 1 - raw;
      const sc = 1 - depth * 0.74;
      const alpha = Math.sin(depth * Math.PI) * 0.35;
      ctx.beginPath();
      ctx.ellipse(cx, cy + depth * ry * 0.45, rx * sc, ry * sc, 0, 0, Math.PI * 2);
      ctx.strokeStyle = `rgba(255, 159, 10, ${alpha.toFixed(3)})`;
      ctx.lineWidth = 1.2;
      ctx.stroke();
    }
    ctx.restore();

    // Back rim (PI..2*PI)
    ctx.beginPath();
    ctx.ellipse(cx, cy, rx, ry, 0, Math.PI, Math.PI * 2);
    ctx.strokeStyle = "#FF6D00";
    ctx.lineWidth = 2.6;
    ctx.stroke();

    // Traversing file pill clipped cleanly at front lip
    const cycle = (t / 2.1) % 1;
    let cardY;
    let cardAlpha = 1;
    if (isSending) {
      const m = Math.max(0, Math.min(1, (cycle - 0.1) / 0.75));
      cardY = cy - 78 + easeInOutCubic(m) * 116;
      if (cycle < 0.1) cardAlpha = cycle / 0.1;
      if (cycle > 0.85) cardAlpha = 0;
    } else {
      const m = Math.max(0, Math.min(1, cycle / 0.75));
      cardY = cy + 38 - easeOutCubic(m) * 116;
      if (cycle > 0.82) cardAlpha = Math.max(0, 1 - (cycle - 0.82) / 0.18);
    }

    ctx.save();
    ctx.beginPath();
    ctx.moveTo(cx - rx - 40, 0);
    ctx.lineTo(cx + rx + 40, 0);
    ctx.lineTo(cx + rx + 40, cy);
    ctx.lineTo(cx + rx, cy);
    ctx.ellipse(cx, cy, rx, ry, 0, 0, Math.PI);
    ctx.lineTo(cx - rx - 40, cy);
    ctx.closePath();
    ctx.clip();

    if (cardAlpha > 0.01) {
      drawFilePill(cx, cardY, cardAlpha);
    }
    ctx.restore();

    // Front rim (0..PI)
    ctx.beginPath();
    ctx.ellipse(cx, cy, rx, ry, 0, 0, Math.PI);
    ctx.strokeStyle = "#FF9F0A";
    ctx.lineWidth = 3;
    ctx.stroke();

    ctx.beginPath();
    ctx.ellipse(cx, cy, rx, ry, 0, 0, Math.PI);
    ctx.strokeStyle = "#FFF4D6";
    ctx.lineWidth = 1.1;
    ctx.stroke();

    // Fine tangential sparks
    for (const s of sparks) {
      const th = s.phase + t * 2.1 * s.speed * dir;
      const cosT = Math.cos(th);
      const sinT = Math.sin(th);
      const px = cx + cosT * rx;
      const py = cy + sinT * ry;
      const dx = -rx * sinT * dir;
      const dy = ry * cosT * dir;
      const mag = Math.hypot(dx, dy) || 1;
      const tx = dx / mag;
      const ty = dy / mag;
      const alpha = 0.4 + 0.55 * ((Math.sin(t * 7 + s.phase * 3) + 1) / 2);

      ctx.beginPath();
      ctx.moveTo(px, py);
      ctx.lineTo(px + (tx + cosT * 0.2) * s.len, py + (ty + sinT * 0.2) * s.len);
      ctx.strokeStyle = s.hot
        ? `rgba(255, 244, 214, ${alpha.toFixed(2)})`
        : `rgba(255, 179, 64, ${alpha.toFixed(2)})`;
      ctx.lineWidth = 1.4;
      ctx.lineCap = "round";
      ctx.stroke();
    }

    // Label below portal (isolated inside save/restore)
    ctx.save();
    ctx.fillStyle = "#8E8E93";
    ctx.font = "500 11.5px -apple-system, BlinkMacSystemFont, 'Inter', sans-serif";
    ctx.textAlign = "center";
    ctx.textBaseline = "alphabetic";
    ctx.fillText(isSending ? "PC Windows (Envoi)" : "Android (Réception)", cx, cy + ry + 28);
    ctx.restore();
  }

  const start = performance.now();
  function render(now) {
    const t = (now - start) / 1000;
    ctx.clearRect(0, 0, logicalW, logicalH);

    // Subtle directional link between portals
    ctx.save();
    ctx.beginPath();
    ctx.setLineDash([4, 6]);
    ctx.moveTo(212, 162);
    ctx.lineTo(348, 162);
    ctx.strokeStyle = "rgba(255, 159, 10, 0.28)";
    ctx.lineWidth = 1.2;
    ctx.stroke();
    ctx.restore();

    drawPortal(136, 162, 72, 24, t, true);
    drawPortal(424, 162, 72, 24, t, false);

    requestAnimationFrame(render);
  }
  requestAnimationFrame(render);
})();
