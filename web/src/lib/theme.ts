import { lp } from './prefs'

const FONTS: Record<string, string> = { default: "system-ui, -apple-system, 'Segoe UI', Roboto, Tahoma, sans-serif", tajawal: "'Tajawal', sans-serif", almarai: "'Almarai', sans-serif", amiri: "'Amiri', serif" }
export const FONT_FAMILIES: [string, string][] = [['default', 'الخط الافتراضي'], ['tajawal', 'تجوال'], ['almarai', 'المرائي'], ['amiri', 'أميري (نسخ)']]

/** Applies theme mode, font family, size and weight to the page. */
export function applyAppearance() {
  const mode = lp.theme()
  const dark = mode === 'dark' || (mode === 'system' && window.matchMedia?.('(prefers-color-scheme: dark)').matches)
  const r = document.documentElement
  if (dark) r.dataset.dark = '1'; else delete r.dataset.dark
  r.style.setProperty('--font', FONTS[lp.font()] ?? FONTS.default)
  r.style.setProperty('--scale', String(lp.fontScale()))
  r.style.setProperty('--fw', lp.fontBold() ? '700' : '400')
  document.querySelector('meta[name=theme-color]')?.setAttribute('content', dark ? '#0A0A0A' : '#F5F8FC')
}
