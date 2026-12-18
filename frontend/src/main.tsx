// nexxo-fp: 687549bb
import { useEffect, useState, useRef, type FormEvent } from "react"
import { createRoot } from "react-dom/client"
import { ArrowDownLeft, ArrowUpRight, ChevronDown, ArrowRight, LogOut, Layers, RefreshCw } from "lucide-react"
import { formatInput, parseCents } from "./amount"
import "./style.css"

type Wallet = { id: string; email: string; balance: number }
type Transfer = { id: string; senderId: string; recipientId: string; senderEmail: string | null; recipientEmail: string; amount: number; createdAt: string }
type ActivityPage = { items: Transfer[]; nextCursor: string | null }
type Session = { wallet: Wallet }
const money = (amount: number) => (amount / 100).toLocaleString("en-US", { style: "currency", currency: "USD" })

let access = ""
let pending: Promise<void> | undefined
const tabs = new BroadcastChannel("wallet-auth")
function clearAuth() {
  access = ""
  window.dispatchEvent(new Event("wallet-expired"))
}
tabs.onmessage = clearAuth

async function changeAuth(action: "login" | "refresh" | "logout", credentials?: object) {
  // Serialize cookie rotation across tabs in this browser profile.
  await navigator.locks.request("wallet-auth", async () => {
    const result = await fetch("/api/" + action, {
      method: "POST",
      headers: { "X-Wallet": "1", "Content-Type": "application/json" },
      body: JSON.stringify(credentials),
    })
    if (!result.ok) {
      if (action === "refresh" && result.status === 401) clearAuth()
      throw new Error(action === "login" ? "Check your email and password." : "Could not renew login.")
    }
    access = action === "logout" ? "" : (await result.json()).accessToken
    if (action !== "refresh") tabs.postMessage("changed")
  })
}

function renew() {
  pending ??= changeAuth("refresh").finally(() => { pending = undefined })
  return pending
}

async function api<T>(path: string, body?: object, key?: string): Promise<T> {
  const protectedRoute = path !== "register"
  const send = () => fetch("/api/" + path, {
    method: body ? "POST" : "GET",
    headers: {
      "X-Wallet": "1",
      ...(protectedRoute && { Authorization: "Bearer " + access }),
      ...(body && { "Content-Type": "application/json" }),
      ...(key && { "Idempotency-Key": key }),
    },
    body: JSON.stringify(body),
  })
  const initial = access
  let result = await send()
  if (protectedRoute && result.status === 401 && access) {
    if (access === initial) await renew()
    result = await send()
    if (result.status === 401) clearAuth()
  }
  if (!result.ok) {
    const error = await result.json().catch(() => null)
    throw new Error(error?.message || "Request failed. Try again.")
  }
  return result.status === 201 ? undefined as T : result.json()
}

function Waves() {
  return <svg className="art" viewBox="0 0 500 320" fill="none" stroke="#92ffd0" aria-hidden="true">
    {Array.from({length: 42}, (_, i) => <path key={i}
      d={`M0 ${260+i*3} C 200 ${400-i*3}, 310 ${40+i*6}, 530 ${i*7}`} />)}
  </svg>
}

function Brand() {
  return <div className="flex gap-2 items-center font-bold text-2xl tracking-tight"><Layers/>Nexxo</div>
}

function Access({ enter }: { enter: (session: Session) => void }) {
  const [signup, setSignup] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState("")
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const data = new FormData(event.currentTarget)
    const email = String(data.get("email")).trim().toLowerCase()
    const password = String(data.get("password"))
    setBusy(true)
    setError("")
    try {
      if (signup) {
        await api("register", {email, password})
        setSignup(false)
      }
      await changeAuth("login", {email, password})
      enter({ wallet: await api<Wallet>("wallet") })
    } catch (e) { setError((e as Error).message) }
    finally { setBusy(false) }
  }
  return <main className="min-h-svh grid place-items-center p-4 sm:p-8">
    <div className="grid md:grid-cols-2 w-full max-w-5xl gap-3">
      <section className="hero md:p-12">
        <Brand/>
        <div className="relative z-10 md:mt-24 mt-6 text-3xl md:text-6xl font-medium tracking-tight leading-[1.1]">
          Your money.<br/><span className="text-[#92ffd0]">In motion.</span>
        </div>
        <Waves/>
      </section>
      <form onSubmit={submit} className="panel md:p-14 space-y-6">
        <h1>{signup ? "Create your wallet" : "Welcome back"}</h1>
        <p className="text-slate-600">{signup ? "Start with $100 in demo funds." : "Sign in to your Nexxo wallet."}</p>
        <label>Email address<input name="email" type="email" autoComplete="email" required placeholder="you@example.com" maxLength={254}/></label>
        <label>Password<input name="password" type="password" autoComplete={signup ? "new-password" : "current-password"} required minLength={10} maxLength={100} placeholder="At least 10 characters"/></label>
        {error && <p role="alert" className="text-red-700">{error}</p>}
        <button disabled={busy} className="primary">{signup ? "Create wallet" : "Sign in"}<ArrowRight size={18}/></button>
        <button disabled={busy} className="w-full underline underline-offset-4" type="button" onClick={() => { setSignup(!signup); setError("") }}>
          {signup ? "Already registered? Sign in" : "Create a demo wallet"}
        </button>
      </form>
    </div>
  </main>
}

function Dashboard({ session, logout }: {session: Session; logout: () => void}) {
  const [wallet, setWallet] = useState(session.wallet)
  const [rows, setRows] = useState<Transfer[]>([])
  const [cursor, setCursor] = useState<string | null>(null)
  const [loadingMore, setLoadingMore] = useState(false)
  const [historyError, setHistoryError] = useState("")
  const historyPanel = useRef<HTMLDivElement>(null)
  const nextButton = useRef<HTMLButtonElement>(null)
  const generation = useRef(0)
  const activeCursor = useRef<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState("")
  const [notice, setNotice] = useState("")
  const attempts = useRef(new Map<string,string>())

  async function refresh() {
    const version = ++generation.current
    activeCursor.current = null
    setLoadingMore(false)
    setHistoryError("")
    setBusy(true)
    setError("")
    try {
      const [updated, history] = await Promise.all([
        api<Wallet>("wallet"),
        api<ActivityPage>("transactions/feed?size=10")
      ])
      if (version !== generation.current) return
      setWallet(updated)
      setRows(history.items)
      setCursor(history.nextCursor)
      if (historyPanel.current) historyPanel.current.scrollTop = 0
    } catch {
      if (version === generation.current) setHistoryError("Could not refresh your wallet. Select Refresh to retry.")
    } finally {
      if (version === generation.current) setBusy(false)
    }
  }
  useEffect(() => { void refresh() }, [])

  async function loadMore() {
    if (!cursor || activeCursor.current || busy) return
    const version = generation.current
    activeCursor.current = cursor
    setLoadingMore(true)
    setHistoryError("")
    try {
      const history = await api<ActivityPage>("transactions/feed?size=10&before=" + cursor)
      if (generation.current !== version) return
      setRows(previous => [...previous, ...history.items])
      setCursor(history.nextCursor)
    } catch {
      if (generation.current === version) setHistoryError("Could not load older transactions.")
    } finally {
      if (generation.current === version) {
        activeCursor.current = null
        setLoadingMore(false)
      }
    }
  }

  useEffect(() => {
    const target = nextButton.current
    if (!target || !cursor || busy || loadingMore || historyError || !window.IntersectionObserver) return
    const observer = new IntersectionObserver(entries => {
      if (entries.some(entry => entry.isIntersecting)) void loadMore()
    }, { root: historyPanel.current, rootMargin: "0px 0px 100px" })
    observer.observe(target)
    return () => observer.disconnect()
  }, [cursor, busy, loadingMore, historyError])

  async function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = event.currentTarget
    const data = new FormData(form)
    const recipientEmail = String(data.get("recipient")).trim().toLowerCase()
    const amount = parseCents(String(data.get("amount")))
    setNotice("")
    setError("")
    if (!Number.isSafeInteger(amount) || amount < 1 || amount > 100000000) {
      setError("Enter an amount between $0.01 and $1,000,000.")
      return
    }
    setBusy(true)
    const payload = {recipientEmail, amount, expectedSenderId: wallet.id}
    const signature = JSON.stringify(payload)
    try {
      const key = attempts.current.get(signature) ?? crypto.randomUUID()
      attempts.current.set(signature, key)
      await api<Transfer>("transfers", payload, key)
      attempts.current.delete(signature)
      setNotice(`Sent ${money(amount)} to ${recipientEmail}.`)
      form.reset()
      await refresh()
    } catch (e) { setError((e as Error).message + " Retry with the same details to reuse this request.") }
    finally { setBusy(false) }
  }

  return <main className="max-w-6xl mx-auto p-4 sm:p-8">
    <header className="flex items-center justify-between gap-4 pb-8">
      <Brand/><span className="ml-auto hidden sm:block truncate">{wallet.email}</span>
      <button disabled={busy} onClick={logout}><LogOut size={17}/> Sign out</button>
    </header>
    <div className="grid md:grid-cols-[1fr_22rem] gap-5 items-start">
      <section className="hero min-h-56">
        <Waves/>
        <div className="relative">
          <p>Available balance · USD</p>
          <h1 className="mt-3 text-4xl sm:text-5xl break-all">{money(wallet.balance)}</h1>
          <p className="mt-10 text-sm text-[#92ffd0] break-all">{wallet.email}</p>
        </div>
      </section>
      <form className="panel space-y-5 md:row-span-2" onSubmit={send}>
        <h2>Send money</h2>
        <label>Recipient email<input disabled={busy} type="email" name="recipient" placeholder="name@example.com" required maxLength={254}/></label>
        <label>Amount (USD)
          <input disabled={busy} name="amount" inputMode="decimal" required placeholder="0.00"
            pattern="([0-9]+|[0-9]{1,3}(,[0-9]{3})+)([.][0-9]{1,2})?"
            title="Enter dollars with up to two decimal places, e.g. 10,000.50"
            onBeforeInput={event => {
              if (event.data === ",") event.preventDefault()
            }}
            onInput={event => {
              const field = event.currentTarget
              const edit = event.nativeEvent as InputEvent
              if (edit.isComposing) return
              const result = formatInput(field.value, field.selectionStart ?? field.value.length, edit.inputType ?? "")
              if (result) {
                field.value = result.text
                field.setSelectionRange(result.position, result.position)
              }
            }}/>
        </label>
        <button className="primary" disabled={busy}>Send money <ArrowUpRight size={18}/></button>
        {notice && <p className="text-emerald-800 break-words" role="status">{notice}</p>}
        {error && <p className="text-red-700" role="alert">{error}</p>}
      </form>
      <section className="panel min-w-0">
        <div className="flex justify-between mb-4">
          <h2>Activity</h2>
          <button disabled={busy} onClick={() => refresh()}><RefreshCw size={16}/> Refresh</button>
        </div>
        <div ref={historyPanel} role="region" aria-label="Transaction history" tabIndex={0}
          className="max-h-[min(55vh,30rem)] overflow-y-auto pr-2">
          {rows.map(row => {
            const sent = row.senderId === wallet.id
            const grant = row.senderId === "00000000-0000-0000-0000-000000000000"
            const sender = grant ? "Nexxo demo treasury" : row.senderEmail
            const title = grant ? "Opening credit" : sent ? "Sent to " + row.recipientEmail : "Received from " + sender
            return <details key={row.id} className="group border-t border-black/10 py-4">
              <summary className="flex items-center cursor-pointer gap-3">
                <span className="bg-[#e6f3eb] p-2 rounded-full hidden sm:block">{sent ? <ArrowUpRight/> : <ArrowDownLeft/>}</span>
                <span className="min-w-0 font-semibold"><span className="block truncate">{title}</span>
                  <time className="block text-xs font-normal text-slate-600">{new Date(row.createdAt).toLocaleString()}</time>
                </span>
                <strong className={`ml-auto whitespace-nowrap tabular-nums ${sent ? "" : "text-emerald-700"}`}>{sent ? "−" : "+"}{money(row.amount)}</strong>
                <ChevronDown aria-hidden="true" size={16} className="shrink-0 text-slate-500 group-open:rotate-180"/>
              </summary>
              <dl className="mt-4 grid grid-cols-[auto_minmax(0,1fr)] gap-x-4 gap-y-3 rounded-2xl bg-slate-50 p-4 text-sm">
                <dt className="text-slate-600">Sender</dt>
                <dd className="break-all text-right font-medium">{sender}{sent && " (you)"}</dd>
                <dt className="text-slate-600">Recipient</dt>
                <dd className="break-all text-right font-medium">{row.recipientEmail}{!sent && " (you)"}</dd>
                <dt className="text-slate-600">Transaction ID</dt>
                <dd className="break-all text-right font-mono text-xs select-all">{row.id}</dd>
              </dl>
            </details>
          })}
          {!busy && !historyError && !rows.length && <p>No activity to show.</p>}
          {historyError && <p role="alert" className="text-red-700 text-sm">{historyError}</p>}
          {cursor && <button ref={nextButton} disabled={busy || loadingMore} onClick={loadMore}
            className="w-full py-3 text-emerald-800">
            {loadingMore ? "Loading…" : "Load older transactions"}
          </button>}
          {!cursor && rows.length > 0 && <p className="text-center text-xs text-slate-500 py-2">End of activity</p>}
        </div>
      </section>
    </div>
  </main>
}

function App() {
  const [session, setSession] = useState<Session>()
  const [loading, setLoading] = useState(true)
  useEffect(() => {
    const clear = () => setSession(undefined)
    window.addEventListener("wallet-expired", clear)
    renew().then(() => api<Wallet>("wallet")).then(wallet => setSession({wallet})).catch(clear).finally(() => setLoading(false))
    return () => window.removeEventListener("wallet-expired", clear)
  }, [])
  async function logout() {
    try {
      await changeAuth("logout")
      setSession(undefined)
    } catch {
      window.alert("Unable to confirm sign out. Check your connection and try again.")
    }
  }
  if (loading) return <main className="p-8">Loading wallet…</main>
  return session ? <Dashboard session={session} logout={logout}/> : <Access enter={setSession}/>
}

createRoot(document.getElementById("root")!).render(<App/>)
