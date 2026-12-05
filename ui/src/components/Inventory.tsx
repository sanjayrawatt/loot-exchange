import { useState, type FormEvent } from 'react'
import { api, errorText, type Item, type ItemType, shortId } from '../api'
import { Notice, RarityTag, StatusBadge } from './ui'

function ListForm({ item, name, onListed }: { item: Item; name: string; onListed: (text: string, error: boolean) => void }) {
  const [busy, setBusy] = useState(false)
  const inputId = `price-${item.itemId}`

  const submit = async (e: FormEvent<HTMLFormElement>) => {
    e.preventDefault()
    const price = Number(new FormData(e.currentTarget).get('price'))
    setBusy(true)
    try {
      await api.placeListing(item.itemId, price)
      onListed(`Listed ${name} for ${price}. It goes into escrow, then onto the book.`, false)
    } catch (err) {
      onListed(errorText(err), true)
    } finally {
      setBusy(false)
    }
  }

  return (
    <form className="row-form" onSubmit={submit}>
      <label htmlFor={inputId} className="visually-hidden">
        Price for {name} {shortId(item.itemId)}
      </label>
      <input id={inputId} name="price" type="number" min={1} max={1000000000} step={1} required inputMode="numeric" placeholder="price" />
      <button type="submit" disabled={busy}>
        Sell
      </button>
    </form>
  )
}

export function Inventory({
  items,
  types,
  onChanged,
}: {
  items: Item[] | undefined
  types: ItemType[]
  onChanged: () => void
}) {
  const [message, setMessage] = useState<{ text: string; error: boolean }>()
  const typeOf = (id: string) => types.find((t) => t.typeId === id)

  return (
    <section className="card" aria-labelledby="inv-title">
      <h2 id="inv-title">My items</h2>
      {!items ? (
        <p className="muted">Loading…</p>
      ) : items.length === 0 ? (
        <p className="muted">No items yet. An admin can mint some for you.</p>
      ) : (
        <div className="table-wrapper" tabIndex={0} role="region" aria-label="My items table">
          <table>
            <thead>
              <tr>
                <th scope="col">Item</th>
                <th scope="col">State</th>
                <th scope="col">Sell</th>
              </tr>
            </thead>
            <tbody>
              {items.map((i) => (
                <tr key={i.itemId}>
                  <th scope="row">
                    {typeOf(i.typeId)?.name ?? i.typeId} <RarityTag rarity={typeOf(i.typeId)?.rarity} />
                    <div className="mono muted">{shortId(i.itemId)}</div>
                  </th>
                  <td>
                    <StatusBadge status={i.state} />
                  </td>
                  <td>
                    {i.state === 'OWNED' ? (
                      <ListForm
                        item={i}
                        name={typeOf(i.typeId)?.name ?? i.typeId}
                        onListed={(text, error) => {
                          setMessage({ text, error })
                          onChanged()
                        }}
                      />
                    ) : (
                      <span className="muted">in escrow</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <Notice text={message?.text} tone={message?.error ? 'error' : 'ok'} />
    </section>
  )
}
