import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import { api } from './api'

const googleClientId = import.meta.env.VITE_GOOGLE_CLIENT_ID as string | undefined

declare global {
  interface Window {
    google?: { accounts: { id: {
      initialize: (options: { client_id: string; callback: (response: { credential: string }) => void }) => void
      renderButton: (target: HTMLElement, options: Record<string, string>) => void
    } } }
  }
}

export default function AuthPage() {
  const { pathname, search } = useLocation()
  const navigate = useNavigate()
  const googleButton = useRef<HTMLDivElement>(null)
  const mode = pathname === '/sign-up' ? 'register' : pathname === '/forgot-password' ? 'forgot-password' : pathname === '/forgot-email' ? 'forgot-email' : pathname === '/reset-password' ? 'reset-password' : pathname === '/verify-email' ? 'verify-email' : 'login'
  const [email, setEmail] = useState('')
  const [phone, setPhone] = useState('')
  const [password, setPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [code, setCode] = useState('')
  const [challengeId, setChallengeId] = useState('')
  const [maskedEmails, setMaskedEmails] = useState<string[]>([])
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')

  useEffect(() => {
    if (mode !== 'verify-email') return
    const token = new URLSearchParams(search).get('token')
    if (!token) return
    setBusy(true); setError('')
    void api.verifyEmail(token).then(async (result) => {
      setMessage(result.message)
      await api.restoreSession().catch(() => undefined)
    }).catch((cause: unknown) => setError(cause instanceof Error ? cause.message : 'Email verification failed.'))
      .finally(() => setBusy(false))
  }, [mode, search])

  useEffect(() => {
    const target = googleButton.current
    if (!googleClientId || !target || (mode !== 'login' && mode !== 'register')) return
    const mount = () => {
      if (!window.google) return
      target.replaceChildren()
      window.google.accounts.id.initialize({ client_id: googleClientId, callback: async ({ credential }) => {
        setBusy(true); setError('')
        try { await api.googleLogin(credential); navigate('/') }
        catch (cause) { setError(cause instanceof Error ? cause.message : 'Google sign-in failed.') }
        finally { setBusy(false) }
      } })
      window.google.accounts.id.renderButton(target, { theme: 'outline', size: 'large', shape: 'rectangular', width: '320', text: 'continue_with' })
    }
    const existing = document.getElementById('google-identity-sdk') as HTMLScriptElement | null
    if (window.google) mount()
    else if (existing) existing.addEventListener('load', mount, { once: true })
    else {
      const script = document.createElement('script'); script.id = 'google-identity-sdk'; script.src = 'https://accounts.google.com/gsi/client'; script.async = true; script.defer = true; script.onload = mount; document.head.append(script)
    }
    return () => { target.replaceChildren() }
  }, [mode, navigate])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); setBusy(true); setError(''); setMessage('')
    try {
      if (mode === 'login') { await api.login({ email, password }); navigate('/') }
      else if (mode === 'register') { await api.register({ email, password, phone }); setMessage('Account created. Verify your email before linking reservations.'); navigate('/verify-email') }
      else if (mode === 'forgot-password') { const result = await api.forgotPassword(email); setMessage(result.message) }
      else if (mode === 'verify-email') { const result = await api.resendVerification(email); setMessage(result.message) }
      else if (mode === 'reset-password') { const token = new URLSearchParams(search).get('token') ?? ''; const result = await api.resetPassword(token, newPassword); setMessage(result.message); setTimeout(() => navigate('/sign-in'), 1200) }
      else if (mode === 'forgot-email' && !challengeId) { const result = await api.startEmailRecovery(phone); setChallengeId(result.challengeId); setMessage(result.message) }
      else if (mode === 'forgot-email') { const result = await api.verifyEmailRecovery(challengeId, code); setMaskedEmails(result.maskedEmails); setMessage('Verified. These masked email addresses match your phone number.') }
    } catch (cause) { setError(cause instanceof Error ? cause.message : 'We could not complete that request.') }
    finally { setBusy(false) }
  }

  const title = mode === 'register' ? 'Make room for a getaway.' : mode === 'forgot-password' ? 'Let’s get you back in.' : mode === 'forgot-email' ? 'Find your sign-in email.' : mode === 'reset-password' ? 'Choose a new password.' : mode === 'verify-email' ? 'Verify your email.' : 'Welcome back.'
  const subtitle = mode === 'register' ? 'Create an account for a more personal stay.' : mode === 'login' ? 'Sign in to manage your LuxeStay account.' : mode === 'verify-email' ? 'Check your inbox for a one-time verification link.' : 'We’ll help you securely recover your account.'

  return <main className="auth-page"><Link to="/" className="back-link">← BACK TO LUXESTAY</Link><section className="auth-card">
    <p className="eyebrow eyebrow-dark"><span className="eyebrow-line" /> LUXESTAY ACCOUNT</p><h1>{title}</h1><p className="auth-subtitle">{subtitle}</p>
    {mode === 'forgot-email' && maskedEmails.length > 0 ? <div className="auth-result"><span>VERIFIED EMAIL{maskedEmails.length > 1 ? 'S' : ''}</span>{maskedEmails.map((masked) => <strong key={masked}>{masked}</strong>)}</div> : <form onSubmit={submit} className="auth-form">
      {(mode === 'login' || mode === 'register' || mode === 'forgot-password') && <label>Email address<input type="email" autoComplete="email" required maxLength={254} value={email} onChange={(e) => setEmail(e.target.value)} placeholder="you@example.com" /></label>}
      {mode === 'verify-email' && !new URLSearchParams(search).get('token') && <label>Email address<input type="email" autoComplete="email" required maxLength={254} value={email} onChange={(e) => setEmail(e.target.value)} placeholder="you@example.com" /></label>}
      {mode === 'register' && <label>Mobile number<input type="tel" autoComplete="tel" required maxLength={30} value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="+63 9XX XXX XXXX" /></label>}
      {(mode === 'login' || mode === 'register') && <label>Password<input type="password" autoComplete={mode === 'login' ? 'current-password' : 'new-password'} required minLength={12} maxLength={72} value={password} onChange={(e) => setPassword(e.target.value)} placeholder="At least 12 characters" /></label>}
      {mode === 'reset-password' && <label>New password<input type="password" autoComplete="new-password" required minLength={12} maxLength={72} value={newPassword} onChange={(e) => setNewPassword(e.target.value)} placeholder="At least 12 characters" /></label>}
      {mode === 'forgot-email' && <><label>Mobile number on your account<input type="tel" autoComplete="tel" required maxLength={30} disabled={Boolean(challengeId)} value={phone} onChange={(e) => setPhone(e.target.value)} placeholder="+63 9XX XXX XXXX" /></label>{challengeId && <label>Six-digit SMS code<input inputMode="numeric" autoComplete="one-time-code" pattern="[0-9]{6}" required maxLength={6} value={code} onChange={(e) => setCode(e.target.value)} placeholder="000000" /></label>}</>}
      {error && <p className="auth-error" role="alert">{error}</p>}{message && <p className="auth-message" role="status">{message}</p>}
      {!(mode === 'verify-email' && new URLSearchParams(search).get('token')) && <button className="booking-submit auth-submit" disabled={busy || (mode === 'reset-password' && !new URLSearchParams(search).get('token'))}>{busy ? 'Please wait…' : mode === 'login' ? 'Sign in' : mode === 'register' ? 'Create account' : mode === 'forgot-password' ? 'Send reset instructions' : mode === 'reset-password' ? 'Update password' : mode === 'verify-email' ? 'Resend verification link' : challengeId ? 'Verify code' : 'Send verification code'} <span>↗</span></button>}
    </form>}
    {(mode === 'login' || mode === 'register') && <><div className="auth-divider"><span>OR CONTINUE WITH</span></div>{googleClientId ? <div ref={googleButton} className="google-button" /> : <p className="auth-hint">Google sign-in becomes available after a Google OAuth client ID is configured.</p>}</>}
    {mode === 'login' && <div className="auth-links"><Link to="/forgot-password">Forgot password?</Link><Link to="/forgot-email">Forgot email?</Link><span>New to LuxeStay? <Link to="/sign-up">Create an account</Link></span></div>}
    {mode === 'register' && <p className="auth-switch">Already have an account? <Link to="/sign-in">Sign in</Link></p>}
    {(mode === 'forgot-password' || mode === 'forgot-email' || mode === 'reset-password' || mode === 'verify-email') && <p className="auth-switch"><Link to="/sign-in">Return to sign in</Link></p>}
  </section><p className="auth-privacy">Your account details are protected. Never share your password or verification code.</p></main>
}
