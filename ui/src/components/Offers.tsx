import { useState, type FormEvent } from 'react'
import { api, coins, errorText, type Item, type ItemType, type Offer, shortId } from '../api'
import { Notice, StatusBadge } from './ui'

function ItemChoices({
  legend,
  name,
  items,
  types,
}: {
  legend: string
  name: string
  items: Item[]
  types: ItemType[]
}) {
  const label = (i: Item) => `${types.find((t) => t.typeId === i.typeId)?.name ?? i.typeId} (${shortId(i.itemId)})`
  return (
    <fieldset>
      <legend>{legend}</legend>
      {items.length === 0 && <p className="muted small">No free items.</p>}
      {items.map((i) => (
        <div key={i.itemId} className="check">
          <input type="checkbox" id={`${name}-${i.itemId}`} name={name} value={i.itemId} />
          <label htmlFor={`${name}-${i.itemId}`}>{label(i)}</label>
        </div>
      ))}
    </fieldset>
  )
}

function NewOfferForm({
  me,
  myItems,
  types,
  onSent,
}: {
  me: string
  myItems: Item[]
  types: ItemType[]
  onSent: () => void
}) {
  const [recipient, setRecipient] = useState('')
  const [theirItems, setTheirItems] = useState<Item[]>()
  const [message, setMessage] = useState<{ text: string; error: boolean }>()
  const [busy, setBusy] = useState(false)

  const loadTheirs = async () => {
    setTheirItems(undefined)
    try {
      setTheirItems((await api.items(recipient)).filter((i) => i.state === 'OWNED'))
    } catch (err) {
      setMessage({ text: errorText(err), error: true })
    }
  }

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const form = new FormData(e.currentTarget)
    setBusy(true)
    try {
      const offer = await api.propose({
        recipientId: recipient,
        proposerItems: form.getAll('give').map(String),
        proposerCoins: Number(form.get('giveCoins') || 0),
        recipientItems: form.getAll('want').map(String),
        recipientCoins: Number(form.get('wantCoins') || 0),
      })
      setMessage({ text: `Offer ${shortId(offer.offerId)} sent to ${recipient}. Your side is put in escrow first.`, error: false })
      onSent()
    } catch (err) {
      setMessage({ text: errorText(err), error: true })
    } finally {
      setBusy(false)
    }
  }

  return (
    <form onSubmit={submit} aria-labelledby="new-offer-title" className="offer-form">
      <h3 id="new-offer-title">Propose a trade</h3>
      <div className="field">
        <label htmlFor="recipient">Trade with player</label>
        <div className="row">
          <input
            id="recipient"
            name="recipient"
            required
            value={recipient}
            onChange={(e) => {
              setRecipient(e.target.value.trim())
              setTheirItems(undefined)
            }}
            autoCapitalize="none"
            autoCorrect="off"
            spellCheck={false}
          />
          <button type="button" className="secondary" disabled={!recipient || recipient === me} onClick={loadTheirs}>
            Show their items
          </button>
        </div>
      </div>
      <div className="offer-sides">
        <div>
          <ItemChoices legend="You give" name="give" items={myItems.filter((i) => i.state === 'OWNED')} types={types} />
          <div className="field">
            <label htmlFor="giveCoins">You add coins</label>
            <input id="giveCoins" name="giveCoins" type="number" min={0} step={1} defaultValue={0} inputMode="numeric" />
          </div>
        </div>
        <div>
          {theirItems ? (
            <ItemChoices legend={`You get from ${recipient}`} name="want" items={theirItems} types={types} />
          ) : (
            <p className="muted small">Pick a player and load their items.</p>
          )}
          <div className="field">
            <label htmlFor="wantCoins">They add coins</label>
            <input id="wantCoins" name="wantCoins" type="number" min={0} step={1} defaultValue={0} inputMode="numeric" />
          </div>
        </div>
      </div>
      <button type="submit" disabled={busy || !recipient}>
        Send offer
      </button>
      <Notice text={message?.text} tone={message?.error ? 'error' : 'ok'} />
    </form>
  )
}

export function Offers({
  me,
  offers,
  myItems,
  types,
  onChanged,
}: {
  me: string
  offers: Offer[] | undefined
  myItems: Item[]
  types: ItemType[]
  onChanged: () => void
}) {
  const [message, setMessage] = useState<{ text: string; error: boolean }>()

  const act = async (run: () => Promise<Offer>, done: string) => {
    try {
      await run()
      setMessage({ text: done, error: false })
      onChanged()
    } catch (err) {
      setMessage({ text: errorText(err), error: true })
    }
  }

  const side = (items: string[], amount: number) =>
    [items.length ? `${items.length} item${items.length > 1 ? 's' : ''}` : '', amount ? coins(amount) : '']
      .filter(Boolean)
      .join(' + ') || 'nothing'

  return (
    <section className="card" aria-labelledby="offers-title">
      <h2 id="offers-title">Trade offers</h2>
      {offers && offers.length > 0 ? (
        <ul className="offers">
          {offers.map((o) => {
            const incoming = o.recipientId === me
            return (
              <li key={o.offerId}>
                <div>
                  <strong>{incoming ? `${o.proposerId} → you` : `you → ${o.recipientId}`}</strong>{' '}
                  <StatusBadge status={o.status} />
                  <div className="small">
                    {incoming ? 'They give' : 'You give'} {side(o.proposerItems, o.proposerCoins)} ·{' '}
                    {incoming ? 'you give' : 'they give'} {side(o.recipientItems, o.recipientCoins)}
                  </div>
                  {o.reason && <div className="muted small">{o.reason}</div>}
                </div>
                <div className="actions">
                  {incoming && o.status === 'OFFERED' && (
                    <>
                      <button type="button" onClick={() => act(() => api.acceptOffer(o.offerId), 'Accepted: your side goes into escrow, then the swap runs.')}>
                        Accept
                      </button>
                      <button type="button" className="secondary" onClick={() => act(() => api.declineOffer(o.offerId), 'Declined.')}>
                        Decline
                      </button>
                    </>
                  )}
                  {!incoming && (o.status === 'OFFERED' || o.status === 'ESCROWING_PROPOSER') && (
                    <button type="button" className="secondary" onClick={() => act(() => api.cancelOffer(o.offerId), 'Cancelled; your items and coins come back.')}>
                      Cancel
                    </button>
                  )}
                </div>
              </li>
            )
          })}
        </ul>
      ) : (
        <p className="muted">No offers yet.</p>
      )}
      <Notice text={message?.text} tone={message?.error ? 'error' : 'ok'} />
      <NewOfferForm me={me} myItems={myItems} types={types} onSent={onChanged} />
    </section>
  )
}
