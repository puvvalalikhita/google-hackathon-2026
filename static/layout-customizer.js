// DeliverEx Live — Universal Per-Tab Hide & Preview Layout Customizer
// Allows hiding/previewing ANY panel or the sidebar across ALL tabs with automatic grid reflow.

(function () {
  const STORAGE_KEY = "deliverex_hidden_panels_v1";
  const EXPANDED_KEY = "deliverex_expanded_panels_v1";
  const SIDEBAR_KEY = "deliverex_sidebar_hidden_v1";

  const TAB_META = {
    opsView: {
      title: "Live Ops Bento",
      cleanFocusHide: [
        "ops-kpi-strip",
        "ops-flow-strip",
        "ops-sops",
        "ops-stock",
        "ops-radar",
        "ops-pie",
        "ops-cash",
        "ops-latency",
      ],
    },
    rolesView: {
      title: "Role Flow Matrix",
      cleanFocusHide: ["roles-pie", "roles-cash", "roles-latency"],
    },
    insightsView: {
      title: "Insights & ROI",
      cleanFocusHide: ["insights-audit", "insights-golive"],
    },
    commercialView: {
      title: "Commercial SaaS Hub",
      cleanFocusHide: ["comm-usage", "comm-policies", "comm-audit"],
    },
  };

  let hiddenPanels = new Set();
  let expandedPanels = new Set();
  let sidebarHidden = false;
  const openDrawers = new Set();

  function loadState() {
    try {
      const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) || "[]");
      if (Array.isArray(saved)) hiddenPanels = new Set(saved);
      const savedExp = JSON.parse(localStorage.getItem(EXPANDED_KEY) || "[]");
      if (Array.isArray(savedExp)) expandedPanels = new Set(savedExp);
      sidebarHidden = localStorage.getItem(SIDEBAR_KEY) === "1";
    } catch {}
  }

  function saveState() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(Array.from(hiddenPanels)));
      localStorage.setItem(EXPANDED_KEY, JSON.stringify(Array.from(expandedPanels)));
      localStorage.setItem(SIDEBAR_KEY, sidebarHidden ? "1" : "0");
    } catch {}
  }

  function getPanelsForTab(tabId) {
    const root = document.getElementById(tabId);
    if (!root) return [];
    return Array.from(root.querySelectorAll("[data-panel-id]"));
  }

  function isPanelVisible(panelId) {
    return !hiddenPanels.has(panelId);
  }

  function setPanelHidden(panelId, hide) {
    if (hide) hiddenPanels.add(panelId);
    else hiddenPanels.delete(panelId);
    saveState();
    applyAllLayouts();
  }

  function togglePanel(panelId) {
    setPanelHidden(panelId, !hiddenPanels.has(panelId));
  }

  function toggleExpandPanel(panelId) {
    if (expandedPanels.has(panelId)) expandedPanels.delete(panelId);
    else expandedPanels.add(panelId);
    saveState();
    applyAllLayouts();
  }

  function toggleSidebarHidden(forceVal) {
    sidebarHidden = typeof forceVal === "boolean" ? forceVal : !sidebarHidden;
    saveState();
    applySidebarState();
    renderAllTabBars();
  }

  function applySidebarState() {
    document.body.classList.toggle("sidebar-collapsed", sidebarHidden);
    const floatBtn = document.getElementById("floatingSidebarPreviewBtn");
    if (floatBtn) floatBtn.classList.toggle("hidden", !sidebarHidden);
  }

  function applyCleanFocus(tabId) {
    const meta = TAB_META[tabId];
    if (!meta) return;
    const panels = getPanelsForTab(tabId);
    const hideSet = new Set(meta.cleanFocusHide);
    panels.forEach((el) => {
      const id = el.dataset.panelId;
      if (hideSet.has(id)) hiddenPanels.add(id);
      else hiddenPanels.delete(id);
    });
    saveState();
    applyAllLayouts();
    if (typeof showGlassToast === "function") {
      showGlassToast("✨ Clean Focus Applied", `Decluttered ${meta.title}. Click Preview anytime to restore hidden cards.`, "emerald");
    }
  }

  function previewAllInTab(tabId) {
    getPanelsForTab(tabId).forEach((el) => hiddenPanels.delete(el.dataset.panelId));
    saveState();
    applyAllLayouts();
    if (typeof showGlassToast === "function") {
      showGlassToast("👁️ Previewing All Panels", `Restored all panels in ${TAB_META[tabId]?.title || "tab"}.`, "cyan");
    }
  }

  function hideAllInTab(tabId) {
    getPanelsForTab(tabId).forEach((el) => hiddenPanels.add(el.dataset.panelId));
    openDrawers.add(tabId);
    saveState();
    applyAllLayouts();
  }

  function togglePreviewDrawer(tabId) {
    if (openDrawers.has(tabId)) openDrawers.delete(tabId);
    else openDrawers.add(tabId);
    renderTabBar(tabId);
  }

  function injectHideButtonsOnPanels() {
    document.querySelectorAll("[data-panel-id]").forEach((panel) => {
      if (panel.dataset.hideBtnInjected === "1") return;
      panel.dataset.hideBtnInjected = "1";
      panel.classList.add("panel-customizable");

      const id = panel.dataset.panelId;
      const label = panel.dataset.panelLabel || "Panel";

      // Expand / Compact button (skip KPI strip & top banners where expand is unnecessary)
      const allowExpand = id !== "ops-kpi-strip" && id !== "ops-handset";
      let expBtn = null;
      if (allowExpand) {
        expBtn = document.createElement("button");
        expBtn.type = "button";
        expBtn.className = "panel-expand-btn";
        expBtn.dataset.expandFor = id;
        expBtn.title = `Expand ${label}`;
        expBtn.setAttribute("aria-label", `Expand ${label}`);
        expBtn.innerHTML = `<span aria-hidden="true">⤢</span><span>Expand</span>`;
        expBtn.addEventListener("click", (e) => {
          e.stopPropagation();
          toggleExpandPanel(id);
        });
      }

      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "panel-hide-btn";
      btn.title = `Hide ${label}`;
      btn.setAttribute("aria-label", `Hide ${label}`);
      btn.innerHTML = `<span aria-hidden="true">✕</span><span>Hide</span>`;
      btn.addEventListener("click", (e) => {
        e.stopPropagation();
        setPanelHidden(id, true);
      });

      // Prefer placing Expand + Hide neatly inline inside the panel's top header row (zero badge overlap)
      const firstEl = panel.firstElementChild;
      const hasHeaderFlex =
        firstEl &&
        firstEl.tagName === "DIV" &&
        firstEl.classList.contains("flex") &&
        firstEl.classList.contains("justify-between") &&
        id !== "ops-handset";

      if (hasHeaderFlex) {
        btn.classList.add("panel-hide-btn-inline");
        firstEl.classList.add("flex-wrap", "gap-y-1.5");
        if (firstEl.firstElementChild) {
          firstEl.firstElementChild.classList.add("min-w-0");
        }
        const lastChild = firstEl.lastElementChild;
        if (lastChild && lastChild !== firstEl.firstElementChild && lastChild.tagName === "DIV" && lastChild.classList.contains("flex")) {
          lastChild.classList.remove("shrink-0");
          lastChild.classList.add("flex-wrap", "justify-end", "max-w-full");
          if (expBtn) lastChild.appendChild(expBtn);
          lastChild.appendChild(btn);
        } else if (lastChild && lastChild !== firstEl.firstElementChild) {
          const wrap = document.createElement("div");
          wrap.className = "flex flex-wrap items-center justify-end gap-1.5 max-w-full";
          firstEl.replaceChild(wrap, lastChild);
          wrap.appendChild(lastChild);
          if (expBtn) wrap.appendChild(expBtn);
          wrap.appendChild(btn);
        } else {
          const wrap = document.createElement("div");
          wrap.className = "flex flex-wrap items-center justify-end gap-1.5 max-w-full";
          if (expBtn) wrap.appendChild(expBtn);
          wrap.appendChild(btn);
          firstEl.appendChild(wrap);
        }
      } else {
        btn.classList.add("panel-hide-btn-float");
        panel.appendChild(btn);
      }
    });
  }

  function ensureTabLayoutBars() {
    Object.keys(TAB_META).forEach((tabId) => {
      const tabEl = document.getElementById(tabId);
      if (!tabEl) return;
      if (document.getElementById(`layoutBar-${tabId}`)) return;

      const bar = document.createElement("div");
      bar.id = `layoutBar-${tabId}`;
      const isGridTab = tabEl.classList.contains("grid");
      bar.className = `tab-layout-bar glass-4d rounded-2xl px-3.5 py-2.5 flex flex-col gap-2 ${isGridTab ? "lg:col-span-12" : "w-full"}`;
      tabEl.insertBefore(bar, tabEl.firstChild);
    });
  }

  function renderTabBar(tabId) {
    const bar = document.getElementById(`layoutBar-${tabId}`);
    if (!bar) return;
    const panels = getPanelsForTab(tabId);
    const total = panels.length;
    const hiddenList = panels.filter((el) => hiddenPanels.has(el.dataset.panelId));
    const shown = total - hiddenList.length;
    const drawerOpen = openDrawers.has(tabId);
    const title = TAB_META[tabId]?.title || "Workspace";

    const hiddenChipsHtml =
      hiddenList.length > 0
        ? `<div class="flex flex-wrap items-center gap-1.5 pt-1 border-t border-white/10">
            <span class="text-[10px] font-bold uppercase tracking-wider text-slate-400 mr-1">Hidden (click to preview):</span>
            ${hiddenList
              .map((el) => {
                const pid = el.dataset.panelId;
                const plabel = el.dataset.panelLabel || pid;
                return `<button type="button" onclick="window.RajuLayout.showPanel('${pid}')" class="layout-chip-restore px-2.5 py-1 rounded-full text-[11px] font-bold flex items-center gap-1 transition">
                  <span>👁️</span><span>${plabel}</span>
                </button>`;
              })
              .join("")}
          </div>`
        : "";

    const drawerHtml = drawerOpen
      ? `<div class="pt-2 border-t border-white/10 grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4 gap-2">
          ${panels
            .map((el) => {
              const pid = el.dataset.panelId;
              const plabel = el.dataset.panelLabel || pid;
              const isHid = hiddenPanels.has(pid);
              return `<div class="flex items-center justify-between gap-2 rounded-xl px-2.5 py-1.5 glass-well text-[11px]">
                <span class="font-semibold truncate ${isHid ? "text-slate-400 line-through" : "text-white"}">${plabel}</span>
                <button type="button" onclick="window.RajuLayout.togglePanel('${pid}')" class="shrink-0 px-2 py-0.5 rounded-lg font-bold text-[10px] border transition ${
                  isHid
                    ? "bg-emerald-500/20 text-emerald-200 border-emerald-400/45 hover:bg-emerald-500/35"
                    : "bg-rose-500/15 text-rose-200 border-rose-400/35 hover:bg-rose-500/30"
                }">${isHid ? "👁️ Preview" : "🙈 Hide"}</button>
              </div>`;
            })
            .join("")}
        </div>`
      : "";

    bar.innerHTML = `
      <div class="flex flex-wrap items-center justify-between gap-2">
        <div class="flex items-center gap-2 min-w-0">
          <span class="text-[11px] font-extrabold uppercase tracking-wider text-cyan-300 truncate">${title}</span>
          <span class="mono text-[10px] font-bold px-2 py-0.5 rounded-full bg-white/10 text-slate-200 border border-white/15 whitespace-nowrap">${shown}/${total} visible</span>
        </div>
        <div class="flex flex-wrap items-center gap-1.5">
          <button type="button" onclick="window.RajuLayout.toggleDrawer('${tabId}')" class="btn-tactile px-2.5 py-1 rounded-xl text-[11px] font-bold border transition ${
            drawerOpen
              ? "bg-cyan-500/25 text-cyan-100 border-cyan-400/50"
              : "bg-white/10 text-slate-100 border-white/15 hover:bg-white/15"
          }">
            ${drawerOpen ? "✕ Close Hide / Preview" : "👁️ Preview / 🙈 Hide Panels"}
          </button>
          <button type="button" onclick="window.RajuLayout.cleanFocus('${tabId}')" class="btn-tactile px-2.5 py-1 rounded-xl text-[11px] font-bold bg-emerald-500/20 text-emerald-200 border border-emerald-400/40 hover:bg-emerald-500/30" title="Declutter this tab for a clean presentation view">
            ✨ Clean View
          </button>
          ${
            hiddenList.length > 0
              ? `<button type="button" onclick="window.RajuLayout.previewAll('${tabId}')" class="btn-tactile px-2.5 py-1 rounded-xl text-[11px] font-bold bg-amber-500/20 text-amber-200 border border-amber-400/40 hover:bg-amber-500/30">
                  👁️ Preview All
                </button>`
              : `<button type="button" onclick="window.RajuLayout.hideAll('${tabId}')" class="btn-tactile px-2.5 py-1 rounded-xl text-[11px] font-bold bg-rose-500/15 text-rose-200 border border-rose-400/35 hover:bg-rose-500/25">
                  🙈 Hide All
                </button>`
          }
          <button type="button" onclick="window.RajuLayout.toggleSidebar()" class="btn-tactile px-2.5 py-1 rounded-xl text-[11px] font-bold bg-white/10 text-slate-200 border border-white/15 hover:bg-white/15" title="Hide or Preview Left Sidebar">
            ${sidebarHidden ? "👁️ Preview Sidebar" : "🙈 Hide Sidebar"}
          </button>
        </div>
      </div>
      ${hiddenChipsHtml}
      ${drawerHtml}
    `;
  }

  function renderAllTabBars() {
    Object.keys(TAB_META).forEach(renderTabBar);
  }

  function setDynamicGridCols(el, count, maxCols) {
    if (!el) return;
    el.classList.remove(
      "hidden",
      "md:grid-cols-1",
      "md:grid-cols-2",
      "lg:grid-cols-1",
      "lg:grid-cols-2",
      "lg:grid-cols-3",
      "xl:grid-cols-1",
      "xl:grid-cols-2",
      "xl:grid-cols-3",
      "xl:grid-cols-4"
    );
    if (count === 0) {
      el.classList.add("hidden");
      return;
    }
    if (maxCols === 2) {
      el.classList.add(count === 1 ? "md:grid-cols-1" : "md:grid-cols-2");
    } else if (maxCols === 3) {
      if (count === 1) el.classList.add("lg:grid-cols-1");
      else if (count === 2) el.classList.add("lg:grid-cols-2");
      else el.classList.add("lg:grid-cols-3");
    } else if (maxCols === 4) {
      if (count === 1) {
        el.classList.add("md:grid-cols-1", "xl:grid-cols-1");
      } else if (count === 2) {
        el.classList.add("md:grid-cols-2", "xl:grid-cols-2");
      } else if (count === 3) {
        el.classList.add("md:grid-cols-2", "xl:grid-cols-3");
      } else {
        el.classList.add("md:grid-cols-2", "xl:grid-cols-4");
      }
    }
  }

  function reflowOpsView() {
    const isDriverOnly = typeof activeWorkspaceRole !== "undefined" && activeWorkspaceRole === "DRIVER";

    // Middle row: HITL + Ledger
    const midRow = document.getElementById("opsMiddleRow");
    const midCount = (isPanelVisible("ops-hitl") ? 1 : 0) + (isPanelVisible("ops-ledger") ? 1 : 0);
    setDynamicGridCols(midRow, midCount, 2);

    // Bottom row: SOPs + Stock
    const botRow = document.getElementById("opsBottomRow");
    const botCount = (isPanelVisible("ops-sops") ? 1 : 0) + (isPanelVisible("ops-stock") ? 1 : 0);
    setDynamicGridCols(botRow, botCount, 2);
    if (midRow) {
      midRow.classList.toggle("ops-middle-tall", botCount === 0);
    }

    // Right Stage wrapper
    const rightStage = document.getElementById("opsRightStage");
    const handsetSec = document.getElementById("driverHandsetSection");
    const handsetChassis = document.getElementById("driverHandsetChassis");
    const mainBento = document.getElementById("opsMainBentoGrid");

    const rightHasVisible = isPanelVisible("ops-agent-brain") || midCount > 0 || botCount > 0;
    const handsetVisible = isPanelVisible("ops-handset");

    if (!isDriverOnly) {
      if (rightStage) {
        rightStage.classList.toggle("hidden", !rightHasVisible);
        rightStage.classList.toggle("xl:col-span-12", rightHasVisible && !handsetVisible);
        rightStage.classList.toggle("xl:col-span-7", rightHasVisible && handsetVisible);
      }
      if (handsetSec) {
        handsetSec.classList.toggle("xl:col-span-12", handsetVisible && !rightHasVisible);
        handsetSec.classList.toggle("max-w-2xl", handsetVisible && !rightHasVisible);
        handsetSec.classList.toggle("mx-auto", handsetVisible && !rightHasVisible);
        handsetSec.classList.toggle("w-full", handsetVisible && !rightHasVisible);
        handsetSec.classList.toggle("xl:col-span-5", handsetVisible && rightHasVisible);
        handsetSec.classList.toggle("xl:sticky", handsetVisible && rightHasVisible);
        handsetSec.classList.toggle("xl:top-4", handsetVisible && rightHasVisible);
      }
      if (handsetChassis) {
        handsetChassis.classList.toggle("xl:max-h-[calc(100vh-2rem)]", handsetVisible && rightHasVisible);
      }
      if (mainBento) {
        mainBento.classList.toggle("hidden", !handsetVisible && !rightHasVisible);
      }
    }

    // 4-Col Analytics Row
    const analyticsRow = document.getElementById("opsAnalyticsRow");
    const analyticsCount =
      (isPanelVisible("ops-radar") ? 1 : 0) +
      (isPanelVisible("ops-pie") ? 1 : 0) +
      (isPanelVisible("ops-cash") ? 1 : 0) +
      (isPanelVisible("ops-latency") ? 1 : 0);
    setDynamicGridCols(analyticsRow, analyticsCount, 4);
  }

  function reflowRolesView() {
    const chartsRow = document.getElementById("rolesChartsRow");
    const count =
      (isPanelVisible("roles-pie") ? 1 : 0) +
      (isPanelVisible("roles-cash") ? 1 : 0) +
      (isPanelVisible("roles-latency") ? 1 : 0);
    setDynamicGridCols(chartsRow, count, 3);
  }

  function reflowInsightsView() {
    const intel = document.querySelector('[data-panel-id="insights-intel"]');
    const roi = document.querySelector('[data-panel-id="insights-roi"]');
    const intelVis = isPanelVisible("insights-intel");
    const roiVis = isPanelVisible("insights-roi");
    if (intel) {
      intel.classList.toggle("lg:col-span-12", intelVis && !roiVis);
      intel.classList.toggle("lg:col-span-6", intelVis && roiVis);
    }
    if (roi) {
      roi.classList.toggle("lg:col-span-12", roiVis && !intelVis);
      roi.classList.toggle("lg:col-span-6", roiVis && intelVis);
    }
  }

  function reflowCommercialView() {
    const eod = document.querySelector('[data-panel-id="comm-eod"]');
    const rightTop = document.getElementById("commRightColTop");
    const eodVis = isPanelVisible("comm-eod");
    const rightTopVis = isPanelVisible("comm-upi") || isPanelVisible("comm-usage");

    if (rightTop) {
      rightTop.classList.toggle("hidden", !rightTopVis);
      rightTop.classList.toggle("lg:col-span-12", rightTopVis && !eodVis);
      rightTop.classList.toggle("lg:col-span-5", rightTopVis && eodVis);
    }
    if (eod) {
      eod.classList.toggle("lg:col-span-12", eodVis && !rightTopVis);
      eod.classList.toggle("lg:col-span-7", eodVis && rightTopVis);
    }

    const shops = document.querySelector('[data-panel-id="comm-shops"]');
    const rightBot = document.getElementById("commRightColBottom");
    const shopsVis = isPanelVisible("comm-shops");
    const rightBotVis =
      isPanelVisible("comm-business") || isPanelVisible("comm-policies") || isPanelVisible("comm-audit");

    if (rightBot) {
      rightBot.classList.toggle("hidden", !rightBotVis);
      rightBot.classList.toggle("lg:col-span-12", rightBotVis && !shopsVis);
      rightBot.classList.toggle("lg:col-span-6", rightBotVis && shopsVis);
    }
    if (shops) {
      shops.classList.toggle("lg:col-span-12", shopsVis && !rightBotVis);
      shops.classList.toggle("lg:col-span-6", shopsVis && rightBotVis);
    }
  }

  function applyAllLayouts() {
    document.querySelectorAll("[data-panel-id]").forEach((el) => {
      const pid = el.dataset.panelId;
      const isHid = hiddenPanels.has(pid);
      const isExp = expandedPanels.has(pid);
      el.classList.toggle("layout-panel-hidden", isHid);
      el.classList.toggle("layout-panel-expanded", isExp && !isHid);
      const expBtn = el.querySelector(`.panel-expand-btn[data-expand-for="${pid}"]`);
      if (expBtn) {
        expBtn.classList.toggle("is-expanded", isExp);
        expBtn.title = isExp ? `Compact ${el.dataset.panelLabel || "Panel"}` : `Expand ${el.dataset.panelLabel || "Panel"}`;
        expBtn.innerHTML = isExp
          ? `<span aria-hidden="true">⤡</span><span>Compact</span>`
          : `<span aria-hidden="true">⤢</span><span>Expand</span>`;
      }
    });

    applySidebarState();
    reflowOpsView();
    reflowRolesView();
    reflowInsightsView();
    reflowCommercialView();
    renderAllTabBars();

    // Redraw canvases cleanly after layout width changes
    if (typeof cachedErpState !== "undefined" && cachedErpState && typeof renderHybridCharts === "function") {
      setTimeout(() => renderHybridCharts(cachedErpState), 60);
    }
  }

  function initLayoutCustomizer() {
    loadState();
    injectHideButtonsOnPanels();
    ensureTabLayoutBars();
    applyAllLayouts();
  }

  // Expose clean API for buttons & external hooks
  window.RajuLayout = {
    hidePanel: (id) => setPanelHidden(id, true),
    showPanel: (id) => setPanelHidden(id, false),
    togglePanel,
    toggleExpand: toggleExpandPanel,
    toggleDrawer: togglePreviewDrawer,
    cleanFocus: applyCleanFocus,
    previewAll: previewAllInTab,
    hideAll: hideAllInTab,
    toggleSidebar: toggleSidebarHidden,
    refresh: applyAllLayouts,
  };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", initLayoutCustomizer);
  } else {
    initLayoutCustomizer();
  }
})();
