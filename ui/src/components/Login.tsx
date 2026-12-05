import { useState, type FormEvent } from 'react'
import { api, errorText, type Session } from '../api'
import { Notice } from './ui'

export function Login({ onLogin }: { onLogin: (s: Session) => void }) {
  const [mode, setMode] = useState<'login' | 'signup'>('login')
  const [error, setError] = useState<string>()
  const [busy, setBusy] = useState(false)

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const form = new FormData(e.currentTarget)
    const playerId = String(form.get('playerId')).trim()
    const password = String(form.get('password'))
    setBusy(true)
    setError(undefined)
    try {
      onLogin(await (mode === 'login' ? api.login(playerId, password) : api.signup(playerId, password)))
    } catch (err) {
      setError(errorText(err))
    } finally {
      setBusy(false)
    }
  }

  const signup = mode === 'signup'
  return (
    <main className="login">
      <h1 className="logo">
        loot<span>·</span>exchange
      </h1>
      <p className="muted">Buy, sell and swap in-game items. Every trade is all-or-nothing.</p>
      <form className="card" onSubmit={submit} aria-labelledby="login-title">
        <h2 id="login-title">{signup ? 'Create a player' : 'Sign in'}</h2>
        <div className="field">
          <label htmlFor="playerId">Player id</label>
          <input
            id="playerId"
            name="playerId"
            required
            pattern={signup ? '[a-z0-9][a-z0-9_\\-]{2,31}' : undefined}
            maxLength={32}
            autoComplete="username"
            autoCapitalize="none"
            autoCorrect="off"
            spellCheck={false}
            aria-describedby={signup ? 'id-help' : undefined}
          />
          {signup && (
            <span id="id-help" className="hint">
              3-32 characters: lowercase letters, digits, - and _.
            </span>
          )}
        </div>
        <div className="field">
          <label htmlFor="password">Password</label>
          <input
            id="password"
            name="password"
            type="password"
            required
            minLength={signup ? 8 : undefined}
            maxLength={72}
            autoComplete={signup ? 'new-password' : 'current-password'}
            aria-describedby={signup ? 'pw-help' : undefined}
          />
          {signup && (
            <span id="pw-help" className="hint">
              8 or more characters.
            </span>
          )}
        </div>
        <button type="submit" disabled={busy}>
          {signup ? 'Create player' : 'Sign in'}
        </button>
        <button type="button" className="link" onClick={() => setMode(signup ? 'login' : 'signup')}>
          {signup ? 'I already have a player' : 'New here? Create a player'}
        </button>
        <Notice text={error} tone="error" />
      </form>
    </main>
  )
}
