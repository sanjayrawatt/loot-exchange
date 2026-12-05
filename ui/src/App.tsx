import { useCallback, useEffect, useState, type ReactNode } from 'react'
import { api, coins, loadSession, saveSession, setUnauthorizedHandler, type Session } from './api'
import { usePolling } from './usePolling'
import { AdminPanel } from './components/AdminPanel'
import { Inventory } from './components/Inventory'
import { Login } from './components/Login'
import { Market } from './components/Market'
import { MyOrders } from './components/MyOrders'
import { Offers } from './components/Offers'

function TopBar({ me, admin, purse, onLogout }: { me: string; admin: boolean; purse?: ReactNode; onLogout: () => void }) {
  return (
    <header className="topbar">
      <h1 className="logo">
        loot<span>·</span>exchange
      </h1>
      <div className="me">
        <span>
          <strong>{me}</strong>
          {admin && <span className="badge badge-busy">admin</span>}
        </span>
        {purse}
        <button type="button" className="secondary" onClick={onLogout}>
          Sign out
        </button>
      </div>
    </header>
  )
}

function useItemTypes() {
  const types = usePolling(api.itemTypes, 10000, 'types')
  const [picked, setPicked] = useState<string>()
  return { types, itemType: picked ?? types.value?.[0]?.typeId, setPicked }
}

function AdminDesk({ session, onLogout }: { session: Session; onLogout: () => void }) {
  const { types, itemType, setPicked } = useItemTypes()
  return (
    <>
      <TopBar me={session.playerId} admin onLogout={onLogout} />
      <main className="desk">
        <AdminPanel types={types.value ?? []} onChanged={types.refresh} />
        <Market
          types={types.value ?? []}
          itemType={itemType}
          onTypeChange={setPicked}
          canTrade={false}
          onOrderPlaced={types.refresh}
        />
      </main>
    </>
  )
}

function PlayerDesk({ session, onLogout }: { session: Session; onLogout: () => void }) {
  const me = session.playerId
  const { types, itemType, setPicked } = useItemTypes()
  const items = usePolling(() => api.items(me), 2000, `items-${me}`)
  const wallet = usePolling(() => api.wallet(me), 2000, `wallet-${me}`)
  const listings = usePolling(api.myListings, 2000, `listings-${me}`)
  const buyOrders = usePolling(api.myBuyOrders, 2000, `buy-${me}`)
  const offers = usePolling(api.myOffers, 3000, `offers-${me}`)

  const refreshAll = useCallback(() => {
    for (const p of [items, wallet, listings, buyOrders, offers]) p.refresh()
  }, [items, wallet, listings, buyOrders, offers])

  const purse = wallet.value && (
    <span className="purse" aria-label="Wallet">
      {coins(wallet.value.available)} <span className="muted">available</span> · {coins(wallet.value.held)}{' '}
      <span className="muted">on hold</span>
    </span>
  )

  return (
    <>
      <TopBar me={me} admin={false} purse={purse} onLogout={onLogout} />
      <main className="desk">
        <div className="columns">
          <Market
            types={types.value ?? []}
            itemType={itemType}
            onTypeChange={setPicked}
            canTrade
            onOrderPlaced={refreshAll}
          />
          <div className="stack">
            <Inventory items={items.value} types={types.value ?? []} onChanged={refreshAll} />
            <MyOrders listings={listings.value} buyOrders={buyOrders.value} types={types.value ?? []} onChanged={refreshAll} />
          </div>
        </div>
        <Offers me={me} offers={offers.value} myItems={items.value ?? []} types={types.value ?? []} onChanged={refreshAll} />
      </main>
    </>
  )
}

export default function App() {
  const [session, setSession] = useState<Session | null>(loadSession)

  const update = useCallback((s: Session | null) => {
    saveSession(s)
    setSession(s)
  }, [])

  useEffect(() => setUnauthorizedHandler(() => update(null)), [update])

  if (!session) return <Login onLogin={update} />
  const logout = () => update(null)
  return session.roles.includes('ADMIN') ? (
    <AdminDesk session={session} onLogout={logout} />
  ) : (
    <PlayerDesk session={session} onLogout={logout} />
  )
}
