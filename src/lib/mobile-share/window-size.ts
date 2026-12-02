/**
 * Window sizing for the shared screen panel.
 *
 * The main window is a 600px bar that grows to 600px tall when a popover opens
 * (see useWindowResize). When the panel is open, the window also grows to the
 * right and stays tall enough for the shared screen. This module is the single
 * source of truth for that, so every resize call keeps the panel visible.
 */
import { invoke } from "@tauri-apps/api/core";
import { getCurrentWebviewWindow } from "@tauri-apps/api/webviewWindow";

const BAR_WIDTH = 600;
const BAR_HEIGHT = 54;
const EXPANDED_HEIGHT = 600;
const PANEL_HEIGHT = 600;
/** Panel widths include the 8px gap between the bar and the panel. */
const PANEL_WIDTH = {
  /** Phone screens. */
  portrait: 340,
  /** Laptop and desktop screens; fits a 16:9 picture about 680px wide. */
  landscape: 700,
} as const;

export type MobilePanelLayout = keyof typeof PANEL_WIDTH;

let panelOpen = false;
let layout: MobilePanelLayout = "portrait";

export const isMobilePanelOpen = () => panelOpen;

export const getWindowSize = (expanded: boolean) => {
  const height = expanded ? EXPANDED_HEIGHT : BAR_HEIGHT;
  if (!panelOpen) return { width: BAR_WIDTH, height };
  return {
    width: BAR_WIDTH + PANEL_WIDTH[layout],
    height: Math.max(height, PANEL_HEIGHT),
  };
};

const applySize = async () => {
  const { width, height } = getWindowSize(false);
  try {
    await invoke("set_window_height", {
      window: getCurrentWebviewWindow(),
      height,
      width,
    });
  } catch (error) {
    console.error("Failed to resize window for shared screen panel:", error);
  }
};

export const setMobilePanelOpen = async (open: boolean) => {
  panelOpen = open;
  await applySize();
};

/** Widens the panel for landscape screens (computers) and narrows it for phones. */
export const setMobilePanelLayout = async (next: MobilePanelLayout) => {
  if (next === layout) return;
  layout = next;
  if (panelOpen) await applySize();
};
