import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import './index.css'
import App from './App.tsx'
import { FrozenError } from './lib/frozen'
import { toast } from './ui/kit'

// أي محاولة كتابة بعد انتهاء الاشتراك تُمنع في قاعدة البيانات وتظهر هنا كرسالة بدل خطأ
window.addEventListener('unhandledrejection', e => {
  const r: any = e.reason
  if (r instanceof FrozenError || r?.name === 'FrozenError' || r?.inner instanceof FrozenError) { e.preventDefault(); toast(r.message || r.inner.message) }
})

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
if ('serviceWorker' in navigator && import.meta.env.PROD) window.addEventListener('load', () => navigator.serviceWorker.register('/sw.js').catch(() => {}))
