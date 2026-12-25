import { useState } from 'react'
import { api } from '../lib/api'
import { notePhone } from '../lib/saved'
import { Profile } from '../lib/types'
import { PHONE_RULE, phoneLen } from '../lib/util'
import { Btn, Card, Field, Select } from './kit'
import { ContactButtons, whatsappUrl } from './settings'
import { RemoteSettings } from '../lib/types'

export const GOVS = ['بغداد', 'نينوى', 'البصرة', 'ذي قار', 'أربيل', 'السليمانية', 'دهوك', 'كركوك', 'الأنبار', 'ديالى', 'صلاح الدين', 'النجف', 'كربلاء', 'بابل', 'واسط', 'ميسان', 'المثنى', 'القادسية', 'حلبجة']
const CODE_CHARS = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'
const group4 = (s: string) => s.match(/.{1,4}/g)?.join('-') ?? s

export function BrandHeader({ subtitle }: { subtitle: string }) {
  return (
    <div className="brand"><div style={{ fontSize: '1.875rem', fontWeight: 700 }} className="bt">مولدة بلس</div><div className="bs">{subtitle}</div></div>
  )
}

export function AuthScreen({ initialMessage, onDone, onBack }: { initialMessage: string; onDone: (accOwner: string | null) => void; onBack?: () => void }) {
  const [register, setRegister] = useState(false)
  const [email, setEmail] = useState(''), [password, setPassword] = useState(''), [show, setShow] = useState(false)
  const [ownerName, setOwnerName] = useState(''), [phone, setPhone] = useState(''), [gen, setGen] = useState(''), [gov, setGov] = useState(''), [area, setArea] = useState('')
  const [isAcc, setIsAcc] = useState(false), [accMode, setAccMode] = useState<'phone' | 'code'>('phone'), [code, setCode] = useState('')
  const [busy, setBusy] = useState(false), [error, setError] = useState(''), [info, setInfo] = useState(initialMessage)

  const submit = async () => {
    setError(''); setInfo('')
    const em = email.trim()
    try {
      if (isAcc && !register) {
        let owner: string
        if (accMode === 'code') {
          if (code.length < 16) return setError('اكتب رمز المحاسب كاملاً (16 حرفاً)')
          setBusy(true); owner = await api.accountantLogin(code)
        } else {
          const ph = email.trim()
          if (ph.length !== phoneLen(ph) || !/^\d+$/.test(ph)) return setError(PHONE_RULE)
          if (!password) return setError('اكتب كلمة السر')
          setBusy(true); owner = await api.accountantLoginPhone(ph, password)
        }
        localStorage.setItem('gp_acc_' + api.userId, owner); if (accMode === 'phone') notePhone(api.userId!, email.trim()); api.setOwner(owner); onDone(owner); return
      }
      if (!register) {
        if (!em) return setError('اكتب بريدك الإلكتروني أو رقم هاتفك')
        if (!password) return setError('اكتب كلمة المرور')
        setBusy(true); await api.login(em, password); onDone(null); return
      }
      if (!ownerName.trim()) return setError('اكتب اسمك')
      if (!phone.trim()) return setError('اكتب رقم هاتفك')
      if (!gen.trim()) return setError('اكتب اسم المولدة')
      if (!gov) return setError('اختر المحافظة')
      if (!/^\S+@\S+\.\S+$/.test(em)) return setError('اكتب بريداً إلكترونياً صحيحاً')
      if (password.length < 8) return setError('كلمة المرور يجب أن تكون 8 أحرف أو أكثر')
      setBusy(true)
      const p: Profile = { ownerName: ownerName.trim(), phone: phone.trim(), generatorName: gen.trim(), governorate: gov, area: area.trim() }
      if (await api.signUp(em, password, p)) { onDone(null); return }
      setInfo('تم إنشاء حسابك. تفقّد بريدك الإلكتروني (وصندوق الرسائل غير المرغوبة) واضغط على رابط التأكيد الذي وصلك، ثم عُد وسجّل الدخول.')
      setRegister(false)
    } catch (e: any) { setError(e.message || 'حدث خطأ غير متوقع، حاول مرة أخرى') }
    setBusy(false)
  }
  const eye = <Btn kind="text" size="sm" onClick={() => setShow(!show)}>{show ? 'إخفاء' : 'إظهار'}</Btn>
  return (
    <div className="grad scroll" style={{ minHeight: '100%', padding: '40px 20px', display: 'flex', flexDirection: 'column', alignItems: 'center', gap: 18 }}>
      {onBack && <Btn kind="text" onClick={onBack} style={{ alignSelf: 'flex-start' }}>‹ الحسابات المحفوظة</Btn>}
      <img src="/icon-512.png" width={96} height={96} style={{ borderRadius: 22 }} alt="مولدة بلس" />
      <h1 style={{ margin: 0, fontSize: '1.75rem' }}>مولدة بلس</h1>
      <div className="sub">{isAcc && !register ? 'دخول المحاسب' : register ? 'أنشئ حسابك وابدأ تجربتك المجانية' : 'أهلاً بعودتك، سجّل دخولك للمتابعة'}</div>
      <Card style={{ width: '100%', maxWidth: 440, borderRadius: 24, padding: 18 }}>
        <div className="col gap10">
          {register && <>
            <Field label="اسم صاحب المولدة" value={ownerName} onChange={setOwnerName} />
            <Field label="رقم الهاتف" value={phone} onChange={v => setPhone(v.replace(/\D/g, '').slice(0, 11))} inputMode="numeric" dir="ltr" />
            <Field label="اسم المولدة" value={gen} onChange={setGen} />
            <Select label="اختر المحافظة" value={gov} onChange={setGov} options={[['', 'اختر المحافظة'], ...GOVS.map(g => [g, g] as [string, string])]} />
            <Field label="المنطقة" value={area} onChange={setArea} />
          </>}
          {isAcc && !register ? (accMode === 'code'
            ? <Field label="رمز المحاسب" value={group4(code)} onChange={v => setCode(v.toUpperCase().split('').filter(c => CODE_CHARS.includes(c)).join('').slice(0, 16))} dir="ltr" hint={`${code.length}/16`} />
            : <>
              <Field label="رقم الهاتف" value={email} onChange={v => setEmail(v.replace(/\D/g, '').slice(0, 11))} inputMode="numeric" dir="ltr" hint={`${email.length}/${phoneLen(email)}`} />
              <Field label="كلمة السر" type={show ? 'text' : 'password'} value={password} onChange={setPassword} right={eye} /></>)
            : <>
              <Field label={register ? 'البريد الإلكتروني' : 'البريد الإلكتروني أو رقم الهاتف'} value={email} onChange={setEmail} dir="ltr" onEnter={submit} />
              <Field label="كلمة المرور" type={show ? 'text' : 'password'} value={password} onChange={setPassword} right={eye} onEnter={submit} /></>}
          {!register && <label className="row gap8" style={{ cursor: 'pointer' }}><span className={`box ${isAcc ? 'on' : ''}`} onClick={() => setIsAcc(!isAcc)} /><span onClick={() => setIsAcc(!isAcc)}>أنا محاسب</span></label>}
          {isAcc && !register && <div className="row gap8"><Btn kind={accMode === 'phone' ? 'round' : 'out round'} onClick={() => setAccMode('phone')} style={{ flex: 1 }}>الهاتف</Btn><Btn kind={accMode === 'code' ? 'round' : 'out round'} onClick={() => setAccMode('code')} style={{ flex: 1 }}>الرمز</Btn></div>}
          {info && <div className="pri small">{info}</div>}
          {error && <div className="err small">{error}</div>}
          <Btn kind="round" full busy={busy} onClick={submit}>{register ? 'إنشاء الحساب' : 'دخول'}</Btn>
        </div>
      </Card>
      {!(isAcc && !register) && <Btn kind="text" onClick={() => { setRegister(!register); setError(''); setInfo('') }}>{register ? 'لدي حساب، تسجيل الدخول' : 'ليس لدي حساب؟ أنشئ حساباً جديداً (تجربة مجانية)'}</Btn>}
    </div>)
}

export function NoticeScreen({ title, body, onRetry }: { title: string; body: string; onRetry: () => void }) {
  return <div className="col center" style={{ height: '100%', padding: 28, gap: 12, textAlign: 'center' }}><h2 style={{ margin: 0 }}>{title}</h2><div className="sub">{body}</div><Btn onClick={onRetry} style={{ marginTop: 12, borderRadius: 14 }}>إعادة المحاولة</Btn></div>
}

export function LockedScreen({ settings, onRetry, onLogout }: { settings: RemoteSettings; onRetry: () => void; onLogout: () => void }) {
  const none = !whatsappUrl(settings) && !settings.telegramLink && !settings.supportLink && !settings.websiteLink
  return (
    <div className="scroll" style={{ height: '100%' }}>
      <BrandHeader subtitle="انتهت مدة اشتراكك" />
      <div className="col gap12" style={{ padding: 24 }}>
        <div>لمتابعة استخدام التطبيق وتفعيل اشتراكك، تواصل معنا:</div>
        <ContactButtons s={settings} />
        {none && <div className="sub">سيتم إضافة وسيلة التواصل قريباً.</div>}
        <Btn kind="out" full onClick={onRetry} style={{ borderRadius: 14, marginTop: 6 }}>تم التفعيل، تحديث</Btn>
        <Btn kind="text" full onClick={onLogout}>تسجيل الخروج</Btn>
      </div>
    </div>)
}
