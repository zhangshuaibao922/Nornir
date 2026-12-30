/* ==========================================================================
   Nornir（诺伦）Website Interactions — Apple Fluid Motion & Live Widget Demo
   ========================================================================== */

(() => {
  const html = document.documentElement;
  const reducedMotion = window.matchMedia("(prefers-reduced-motion: reduce)");

  /* ------------------------------------------------------------------------
     1. Adaptive Light / Dark Theme (Respects OS + Manual Toggle)
     ------------------------------------------------------------------------ */
  const osDarkQuery = window.matchMedia("(prefers-color-scheme: dark)");

  function applyTheme(theme) {
    html.dataset.theme = theme;
    syncThemeImages(theme);
  }

  function syncThemeImages(theme) {
    const key = theme === "dark" ? "dark" : "light";
    document.querySelectorAll(".screen-img, .theme-swap-img").forEach((img) => {
      const targetSrc = img.dataset[key];
      if (targetSrc && img.getAttribute("src") !== targetSrc) {
        img.setAttribute("src", targetSrc);
      }
    });
  }

  const savedTheme = localStorage.getItem("nornir_theme");
  applyTheme(savedTheme || (osDarkQuery.matches ? "dark" : "light"));

  osDarkQuery.addEventListener("change", (e) => {
    if (!localStorage.getItem("nornir_theme")) {
      applyTheme(e.matches ? "dark" : "light");
    }
  });

  const themeToggle = document.getElementById("theme-toggle");
  if (themeToggle) {
    themeToggle.addEventListener("click", () => {
      const next = html.dataset.theme === "dark" ? "light" : "dark";
      localStorage.setItem("nornir_theme", next);
      applyTheme(next);
    });
  }

  /* ------------------------------------------------------------------------
     2. Sticky Nav Scroll-Edge Frosted Materialization
     ------------------------------------------------------------------------ */
  const topNav = document.getElementById("top-nav");
  function updateNavScroll() {
    if (!topNav) return;
    topNav.classList.toggle("is-scrolled", window.scrollY > 12);
  }
  updateNavScroll();
  window.addEventListener("scroll", updateNavScroll, { passive: true });

  /* ------------------------------------------------------------------------
     3. Hero Segmented Control + Real iPhone Screenshot Switcher
     ------------------------------------------------------------------------ */
  const CALLOUT_COPY = {
    train: {
      leftKicker: "周计划 · 自然闭环",
      leftBody: "计划内按表开练，计划外自由练自动标记「自由练 ✓」，不再打乱固定模板。",
      rightKicker: "全量原生同步",
      rightBody: "内置 50+ 器械库与正反面肌群热力图，训练记录自动汇总写入系统日历。",
    },
    meals: {
      leftKicker: "拍照算卡 · 份量微调",
      leftBody: "拍照或选图后台识别菜品克重与三大营养素，支持 0.5×–1.5× 快捷倍率重算。",
      rightKicker: "四餐分栏 · 健康写入",
      rightBody: "早/午/晚/加餐一目了然，同步写入 Apple 健康与 Android Health Connect。",
    },
    spend: {
      leftKicker: "零手动 · 自动记账",
      leftBody: "支持 Apple Pay、扣款短信、通知栏监听与轻敲背面截屏本地离线 OCR 记账。",
      rightKicker: "预算节奏 · 防重入账",
      rightBody: "预算进度条叠加「本月已过」时间刻度线，仅记扣款并自带 5 分钟防重机制。",
    },
  };

  const segmented = document.querySelector(".segmented-control");
  const thumb = document.querySelector(".segmented-thumb");
  const segmentBtns = Array.from(document.querySelectorAll(".segment-btn"));
  const screens = {
    train: document.getElementById("screen-train"),
    meals: document.getElementById("screen-meals"),
    spend: document.getElementById("screen-spend"),
  };
  const calloutLeft = document.getElementById("callout-left");
  const calloutRight = document.getElementById("callout-right");
  const calloutLeftKicker = document.getElementById("callout-left-kicker");
  const calloutLeftBody = document.getElementById("callout-left-body");
  const calloutRightKicker = document.getElementById("callout-right-kicker");
  const calloutRightBody = document.getElementById("callout-right-body");

  function positionThumb(btn) {
    if (!thumb || !btn || !segmented) return;
    const parentRect = segmented.getBoundingClientRect();
    const btnRect = btn.getBoundingClientRect();
    const offsetX = btnRect.left - parentRect.left - 5;
    thumb.style.width = `${btnRect.width}px`;
    thumb.style.transform = `translateX(${offsetX}px)`;
  }

  function selectScreen(key) {
    segmentBtns.forEach((btn) => {
      const active = btn.dataset.screen === key;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-selected", String(active));
      if (active) positionThumb(btn);
    });

    Object.entries(screens).forEach(([k, img]) => {
      if (img) img.classList.toggle("is-visible", k === key);
    });

    const copy = CALLOUT_COPY[key];
    if (copy && calloutLeft && calloutRight) {
      calloutLeft.classList.add("is-swapping");
      calloutRight.classList.add("is-swapping");
      window.setTimeout(() => {
        if (calloutLeftKicker) calloutLeftKicker.textContent = copy.leftKicker;
        if (calloutLeftBody) calloutLeftBody.textContent = copy.leftBody;
        if (calloutRightKicker) calloutRightKicker.textContent = copy.rightKicker;
        if (calloutRightBody) calloutRightBody.textContent = copy.rightBody;
        calloutLeft.classList.remove("is-swapping");
        calloutRight.classList.remove("is-swapping");
      }, reducedMotion.matches ? 0 : 120);
    }
  }

  segmentBtns.forEach((btn) => {
    btn.addEventListener("click", () => selectScreen(btn.dataset.screen));
  });

  window.addEventListener("resize", () => {
    const active = segmentBtns.find((b) => b.classList.contains("is-active"));
    if (active) positionThumb(active);
  });

  // Initial thumb layout after font/paint settles
  requestAnimationFrame(() => {
    const active = segmentBtns.find((b) => b.classList.contains("is-active"));
    if (active) positionThumb(active);
  });

  /* ------------------------------------------------------------------------
     4. Interactive Little Norn Live Widget Playground
     ------------------------------------------------------------------------ */
  const widgetMascotImg = document.getElementById("widget-mascot-img");
  const widgetMoodPill = document.getElementById("widget-mood-pill");
  const widgetGlow = document.getElementById("widget-glow");
  const modeBtns = Array.from(document.querySelectorAll(".mode-btn"));
  const panels = {
    workout: document.getElementById("panel-workout"),
    meal: document.getElementById("panel-meal"),
    streak: document.getElementById("panel-streak"),
  };

  let activeWidgetMode = "workout";
  let setsDone = 2;
  const totalSets = 4;
  let restSeconds = 90;
  let isResting = false;
  let restIntervalId = null;

  const wTimer = document.getElementById("w-timer");
  const wSetsDone = document.getElementById("w-sets-done");
  const wProgressFill = document.getElementById("w-progress-fill");
  const wStatusTag = document.getElementById("w-status-tag");
  const wExercise = document.getElementById("w-exercise");

  function popMascot() {
    if (!widgetMascotImg || reducedMotion.matches) return;
    widgetMascotImg.classList.remove("is-popping");
    void widgetMascotImg.offsetWidth;
    widgetMascotImg.classList.add("is-popping");
    window.setTimeout(() => widgetMascotImg.classList.remove("is-popping"), 260);
  }

  function setMascotVisual(src, mood, glowColor) {
    if (widgetMascotImg && widgetMascotImg.getAttribute("src") !== src) {
      widgetMascotImg.setAttribute("src", src);
    }
    if (widgetMoodPill) widgetMoodPill.textContent = mood;
    if (widgetGlow) widgetGlow.style.background = glowColor;
    popMascot();
  }

  function formatMMSS(sec) {
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
  }

  function renderWorkoutWidget() {
    if (wSetsDone) wSetsDone.textContent = String(setsDone);
    if (wProgressFill) wProgressFill.style.width = `${Math.min(100, (setsDone / totalSets) * 100)}%`;
    if (wTimer) wTimer.textContent = isResting ? `休息 ${formatMMSS(restSeconds)}` : "准备下一组";

    if (setsDone >= totalSets) {
      if (wStatusTag) wStatusTag.textContent = "本动作已达标 ✓";
      if (wExercise) wExercise.textContent = "高位下拉机 · 完成 4 组";
      if (activeWidgetMode === "workout") {
        setMascotVisual("./assets/nono_fire.png", "动作完成！", "var(--amber)");
      }
      return;
    }

    if (wStatusTag) wStatusTag.textContent = isResting ? "组间休息倒计时" : "训练中 · 背 + 二头";
    if (wExercise) wExercise.textContent = "高位下拉机";

    if (activeWidgetMode === "workout") {
      if (isResting) {
        setMascotVisual("./assets/nono_rest.png", "歇口气喝口水", "var(--cobalt)");
      } else {
        setMascotVisual("./assets/nono_workout.png", "雷神锤陪练", "var(--emerald)");
      }
    }
  }

  function ensureRestTicker() {
    if (restIntervalId) return;
    restIntervalId = window.setInterval(() => {
      if (!isResting) return;
      if (restSeconds > 1) {
        restSeconds -= 1;
        if (wTimer) wTimer.textContent = `休息 ${formatMMSS(restSeconds)}`;
      } else {
        isResting = false;
        restSeconds = 90;
        renderWorkoutWidget();
      }
    }, 1000);
  }

  const btnAddSet = document.getElementById("btn-add-set");
  const btnAddRest = document.getElementById("btn-add-rest");
  const btnSkipRest = document.getElementById("btn-skip-rest");

  if (btnAddSet) {
    btnAddSet.addEventListener("click", () => {
      if (setsDone >= totalSets) {
        setsDone = 1;
        isResting = true;
        restSeconds = 90;
      } else {
        setsDone += 1;
        isResting = setsDone < totalSets;
        restSeconds = 90;
      }
      ensureRestTicker();
      renderWorkoutWidget();
    });
  }

  if (btnAddRest) {
    btnAddRest.addEventListener("click", () => {
      isResting = true;
      restSeconds += 30;
      ensureRestTicker();
      renderWorkoutWidget();
    });
  }

  if (btnSkipRest) {
    btnSkipRest.addEventListener("click", () => {
      isResting = false;
      restSeconds = 90;
      renderWorkoutWidget();
    });
  }

  // Meal demo actions
  const mHeadline = document.getElementById("m-headline");
  const mSubline = document.getElementById("m-subline");
  const btnLogMealDemo = document.getElementById("btn-log-meal-demo");
  const btnResetMealDemo = document.getElementById("btn-reset-meal-demo");
  let mealLogged = false;

  function renderMealWidget() {
    if (mealLogged) {
      if (mHeadline) mHeadline.textContent = "午餐已记录 · 今日进度稳步推进";
      if (mSubline) mSubline.textContent = "已自动隐藏催饭提示，切回今日训练计划与成长状态。";
      if (activeWidgetMode === "meal") {
        setMascotVisual("./assets/nono_starter.png", "吃饱元气满格", "var(--emerald)");
      }
    } else {
      if (mHeadline) mHeadline.textContent = "该吃午饭啦，小诺伦等你拍餐";
      if (mSubline) mSubline.textContent = "根据过去 14 天拍照时间中位数自动学习，无需手设闹钟。";
      if (activeWidgetMode === "meal") {
        setMascotVisual("./assets/nono_hungry.png", "捧碗等你吃饭", "var(--amber)");
      }
    }
  }

  if (btnLogMealDemo) {
    btnLogMealDemo.addEventListener("click", () => {
      mealLogged = true;
      renderMealWidget();
    });
  }

  if (btnResetMealDemo) {
    btnResetMealDemo.addEventListener("click", () => {
      mealLogged = false;
      renderMealWidget();
    });
  }

  // 4-Tier Streak Growth Selector
  const STREAK_TIERS = {
    starter: {
      img: "./assets/nono_starter.png",
      mood: "世界树幼苗",
      badge: "0–2 天 · 初启",
      days: "已累计 2 天",
      headline: "世界树幼苗形态",
      subline: "开启习惯的第一步，每一次打卡都在浇灌属于你的北欧世界树。",
      glow: "var(--emerald)",
    },
    workout: {
      img: "./assets/nono_workout.png",
      mood: "雷神锤举铁",
      badge: "3–6 天 · 渐入佳境",
      days: "已累计 5 天",
      headline: "迷你雷神锤形态",
      subline: "连续打卡形成稳定节律，小诺伦举起雷神锤陪你突破重量。",
      glow: "var(--emerald)",
    },
    fire: {
      img: "./assets/nono_fire.png",
      mood: "火焰光环",
      badge: "7–13 天 · 燃脂连击",
      days: "已累计 11 天",
      headline: "炽热火焰光环形态",
      subline: "迈过一周门槛，周计划与饮食热量开始呈现肉眼可见的曲线变化。",
      glow: "var(--amber)",
    },
    crown: {
      img: "./assets/nono_crown.png",
      mood: "北欧金冠",
      badge: "14+ 天 · 秩序大师",
      days: "已累计 28 天",
      headline: "北欧金冠荣耀形态",
      subline: "训练、饮食与消费全部织成长期秩序，解锁专属金色皇冠造型。",
      glow: "var(--amber)",
    },
  };

  let currentTier = "starter";
  const streakBtns = Array.from(document.querySelectorAll(".streak-pill"));
  const sTierBadge = document.getElementById("s-tier-badge");
  const sDaysCount = document.getElementById("s-days-count");
  const sHeadline = document.getElementById("s-headline");
  const sSubline = document.getElementById("s-subline");

  function renderStreakWidget(tierKey) {
    currentTier = tierKey;
    const t = STREAK_TIERS[tierKey];
    if (!t) return;
    streakBtns.forEach((b) => b.classList.toggle("is-active", b.dataset.tier === tierKey));
    if (sTierBadge) sTierBadge.textContent = t.badge;
    if (sDaysCount) sDaysCount.textContent = t.days;
    if (sHeadline) sHeadline.textContent = t.headline;
    if (sSubline) sSubline.textContent = t.subline;
    if (activeWidgetMode === "streak") {
      setMascotVisual(t.img, t.mood, t.glow);
    }
  }

  streakBtns.forEach((btn) => {
    btn.addEventListener("click", () => renderStreakWidget(btn.dataset.tier));
  });

  function switchWidgetMode(mode) {
    activeWidgetMode = mode;
    modeBtns.forEach((btn) => {
      const active = btn.dataset.widgetMode === mode;
      btn.classList.toggle("is-active", active);
      btn.setAttribute("aria-selected", String(active));
    });
    Object.entries(panels).forEach(([k, el]) => {
      if (el) el.classList.toggle("is-active", k === mode);
    });

    if (mode === "workout") renderWorkoutWidget();
    if (mode === "meal") renderMealWidget();
    if (mode === "streak") renderStreakWidget(currentTier);
  }

  modeBtns.forEach((btn) => {
    btn.addEventListener("click", () => switchWidgetMode(btn.dataset.widgetMode));
  });

  renderWorkoutWidget();

  /* ------------------------------------------------------------------------
     5. iOS "等待上架 ing" Modal Sheet
     ------------------------------------------------------------------------ */
  const iosModal = document.getElementById("ios-modal");
  const iosModalSheet = iosModal ? iosModal.querySelector(".modal-sheet") : null;
  const iosCloseBtn = document.getElementById("ios-modal-close");
  const iosOkBtn = document.getElementById("ios-modal-ok");
  let lastFocusedTrigger = null;

  function openIosModal(trigger) {
    if (!iosModal) return;
    lastFocusedTrigger = trigger || document.activeElement;
    iosModal.hidden = false;
    document.body.style.overflow = "hidden";
    requestAnimationFrame(() => {
      iosModal.classList.add("is-open");
      if (iosModalSheet) iosModalSheet.focus();
    });
  }

  function closeIosModal() {
    if (!iosModal || iosModal.hidden) return;
    iosModal.classList.remove("is-open");
    document.body.style.overflow = "";
    const delay = reducedMotion.matches ? 0 : 240;
    window.setTimeout(() => {
      iosModal.hidden = true;
      if (lastFocusedTrigger && typeof lastFocusedTrigger.focus === "function") {
        lastFocusedTrigger.focus();
      }
    }, delay);
  }

  document.querySelectorAll("[data-open-ios-modal]").forEach((btn) => {
    btn.addEventListener("click", () => openIosModal(btn));
  });

  if (iosCloseBtn) iosCloseBtn.addEventListener("click", closeIosModal);
  if (iosOkBtn) iosOkBtn.addEventListener("click", closeIosModal);

  if (iosModal) {
    iosModal.addEventListener("click", (e) => {
      if (e.target === iosModal) closeIosModal();
    });
  }

  window.addEventListener("keydown", (e) => {
    if (e.key === "Escape" && iosModal && !iosModal.hidden) {
      closeIosModal();
    }
  });

  /* ------------------------------------------------------------------------
     6. APK Download Status Toast
     ------------------------------------------------------------------------ */
  const toastEl = document.getElementById("toast");
  let toastTimer = null;

  function showToast(message) {
    if (!toastEl) return;
    toastEl.textContent = message;
    toastEl.hidden = false;
    requestAnimationFrame(() => toastEl.classList.add("is-shown"));
    if (toastTimer) window.clearTimeout(toastTimer);
    toastTimer = window.setTimeout(() => {
      toastEl.classList.remove("is-shown");
      window.setTimeout(() => {
        toastEl.hidden = true;
      }, 240);
    }, 3400);
  }

  document.querySelectorAll("[data-apk-download]").forEach((link) => {
    link.addEventListener("click", () => {
      showToast("正在开始下载 Nornir-Android-v1.0.0.apk（31.6 MB）…");
    });
  });

  /* ------------------------------------------------------------------------
     7. Official Launch Film Cinema Overlay & Chapter Seeking
     ------------------------------------------------------------------------ */
  const promoVideo = document.getElementById("promo-video");
  const playOverlay = document.getElementById("film-play-overlay");
  const chapterBtns = Array.from(document.querySelectorAll(".chapter-pill"));
  if (promoVideo) {
    const syncOverlay = () => {
      if (!playOverlay) return;
      const shouldHide = !promoVideo.paused || promoVideo.currentTime > 0.1;
      playOverlay.classList.toggle("is-hidden", shouldHide);
    };

    if (playOverlay) {
      playOverlay.addEventListener("click", () => {
        const p = promoVideo.play();
        if (p && typeof p.catch === "function") p.catch(() => {});
        syncOverlay();
      });
    }

    promoVideo.addEventListener("play", syncOverlay);
    promoVideo.addEventListener("ended", () => {
      if (playOverlay) playOverlay.classList.remove("is-hidden");
    });

    if (chapterBtns.length > 0) {
      const syncActiveChapter = () => {
        const cur = promoVideo.currentTime || 0;
        let activeBtn = chapterBtns[0];
        for (const btn of chapterBtns) {
          const sec = Number(btn.dataset.seek || 0);
          if (cur >= sec - 0.15) activeBtn = btn;
        }
        chapterBtns.forEach((b) => b.classList.toggle("is-active", b === activeBtn));
      };

      chapterBtns.forEach((btn) => {
        btn.addEventListener("click", () => {
          const sec = Number(btn.dataset.seek || 0);
          promoVideo.currentTime = sec;
          const p = promoVideo.play();
          if (p && typeof p.catch === "function") p.catch(() => {});
          syncOverlay();
          syncActiveChapter();
        });
      });

      promoVideo.addEventListener("timeupdate", syncActiveChapter);
    }
  }

  /* ------------------------------------------------------------------------
     8. Smooth Scroll Reveal Observer
     ------------------------------------------------------------------------ */
  const revealEls = document.querySelectorAll(".reveal");
  if (reducedMotion.matches || !("IntersectionObserver" in window)) {
    revealEls.forEach((el) => el.classList.add("is-in-view"));
  } else {
    const observer = new IntersectionObserver(
      (entries) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            entry.target.classList.add("is-in-view");
            observer.unobserve(entry.target);
          }
        });
      },
      { threshold: 0.08, rootMargin: "0px 0px -32px 0px" }
    );
    revealEls.forEach((el) => observer.observe(el));
  }
})();
