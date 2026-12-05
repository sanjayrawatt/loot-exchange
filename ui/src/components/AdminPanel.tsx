import { useState, type FormEvent } from 'react'
import { api, errorText, type ItemType, type Rarity } from '../api'
import { Notice } from './ui'

const RARITIES: Rarity[] = ['COMMON', 'RARE', 'EPIC', 'LEGENDARY']

export function AdminPanel({ types, onChanged }: { types: ItemType[]; onChanged: () => void }) {
  const [message, setMessage] = useState<{ text: string; error: boolean }>()

  const run = (work: (form: FormData) => Promise<string>) => async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const target = e.currentTarget
    try {
      setMessage({ text: await work(new FormData(target)), error: false })
      target.reset()
      onChanged()
    } catch (err) {
      setMessage({ text: errorText(err), error: true })
    }
  }

  return (
    <section className="card admin" aria-labelledby="admin-title">
      <h2 id="admin-title">Admin</h2>
      <div className="admin-grid">
        <form
          aria-labelledby="type-title"
          onSubmit={run(async (f) => {
            const t = await api.putItemType(String(f.get('typeId')), String(f.get('name')), String(f.get('rarity')) as Rarity)
            return `Item type ${t.typeId} saved.`
          })}
        >
          <h3 id="type-title">Item type</h3>
          <div className="field">
            <label htmlFor="typeId">Id</label>
            <input id="typeId" name="typeId" required pattern="[a-z0-9\-]{2,64}" autoCapitalize="none" spellCheck={false} aria-describedby="typeId-help" />
            <span id="typeId-help" className="hint">
              e.g. dragon-blade
            </span>
          </div>
          <div className="field">
            <label htmlFor="typeName">Name</label>
            <input id="typeName" name="name" required maxLength={100} />
          </div>
          <fieldset>
            <legend>Rarity</legend>
            {RARITIES.map((r, i) => (
              <div key={r} className="check">
                <input type="radio" id={`rarity-${r}`} name="rarity" value={r} defaultChecked={i === 0} />
                <label htmlFor={`rarity-${r}`}>{r.toLowerCase()}</label>
              </div>
            ))}
          </fieldset>
          <button type="submit">Save type</button>
        </form>

        <form
          aria-labelledby="mint-title"
          onSubmit={run(async (f) => {
            const item = await api.mint(String(f.get('typeId')), String(f.get('ownerId')).trim())
            return `Minted ${item.typeId} for ${item.ownerId}.`
          })}
        >
          <h3 id="mint-title">Mint an item</h3>
          <div className="field">
            <label htmlFor="mintType">Type</label>
            <select id="mintType" name="typeId" required>
              {types.map((t) => (
                <option key={t.typeId} value={t.typeId}>
                  {t.name}
                </option>
              ))}
            </select>
          </div>
          <div className="field">
            <label htmlFor="mintOwner">For player</label>
            <input id="mintOwner" name="ownerId" required autoCapitalize="none" spellCheck={false} />
          </div>
          <button type="submit" disabled={types.length === 0}>
            Mint
          </button>
        </form>

        <form
          aria-labelledby="coins-title"
          onSubmit={run(async (f) => {
            const w = await api.setCoins(String(f.get('playerId')).trim(), Number(f.get('available')))
            return `${w.playerId} now has ${w.available} coins available.`
          })}
        >
          <h3 id="coins-title">Set coins</h3>
          <div className="field">
            <label htmlFor="coinsPlayer">Player</label>
            <input id="coinsPlayer" name="playerId" required autoCapitalize="none" spellCheck={false} />
          </div>
          <div className="field">
            <label htmlFor="coinsAmount">Available coins</label>
            <input id="coinsAmount" name="available" type="number" min={0} max={1000000000} step={1} required inputMode="numeric" />
          </div>
          <button type="submit">Set coins</button>
        </form>
      </div>
      <Notice text={message?.text} tone={message?.error ? 'error' : 'ok'} />
    </section>
  )
}
