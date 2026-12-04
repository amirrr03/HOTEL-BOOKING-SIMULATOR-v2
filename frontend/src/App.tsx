import { useEffect, useMemo, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { Link, Route, Routes, useLocation, useNavigate, useParams } from 'react-router-dom'
import { useMutation, useQuery } from '@tanstack/react-query'
import { api, getCurrentUser } from './api'
import type { AuthUser } from './api'
import AuthPage from './AuthPage'
import CustomerDashboard from './CustomerDashboard'
import AdminPage from './AdminPage'
import SupportPage from './SupportPage'
import { FaqPage, PrivacyNoticePage } from './GuestInfoPage'
import type { BookingCreate, BookingStatus } from './api'
import { addHotelDays, hotelDateToUtc, isHotelDate, toHotelDate } from './hotelDate'

const php = new Intl.NumberFormat('en-PH', { style: 'currency', currency: 'PHP', maximumFractionDigits: 0 })
const paymentChoices = [
  { method: 'GCASH', label: 'GCash', symbol: 'G' },
  { method: 'MAYA', label: 'Maya', symbol: 'M' },
  { method: 'GRABPAY', label: 'GrabPay', symbol: 'G' },
  { method: 'CARD', label: 'Credit or debit card', symbol: '▭' },
  { method: 'CASH', label: 'Pay at the hotel', symbol: '₱' },
] as const

function Header() {
  const [user, setUser] = useState<AuthUser | null>(getCurrentUser)
  useEffect(() => { const update = () => setUser(getCurrentUser()); window.addEventListener('luxestay-auth', update); return () => window.removeEventListener('luxestay-auth', update) }, [])
  return <header className="topbar"><Link className="brand" to="/" aria-label="LuxeStay home"><span className="brand-mark">L</span><span>Luxe<span className="brand-light">Stay</span></span></Link><nav><a href="#stays">Discover</a><a href="#about">Our story</a></nav>{user ? <div className="account-controls">{(user.role==='ADMIN'||user.role==='STAFF')&&<Link className="nav-cta" to="/admin">Staff</Link>}<Link className="nav-cta" to="/my-bookings">My bookings</Link>{!user.emailVerified && <Link className="nav-cta" to="/verify-email">Verify email</Link>}<button className="nav-cta nav-logout" onClick={() => { void api.logout() }}>Sign out <span aria-hidden="true">↗</span></button></div> : <Link className="nav-cta" to="/sign-in">Sign in <span aria-hidden="true">↗</span></Link>}</header>
}

export function Hero() {
  const [guests, setGuests] = useState('2')
  const [maxPrice, setMaxPrice] = useState('')
  const [checkIn, setCheckIn] = useState('')
  const [checkOut, setCheckOut] = useState('')
  const [searchError, setSearchError] = useState('')
  const [submitted, setSubmitted] = useState(false)
  const cebuToday = toHotelDate(new Date())
  const params = useMemo(() => {
    const search = new URLSearchParams()
    if (submitted && guests) search.set('guests', guests)
    if (submitted && maxPrice) search.set('maxPrice', maxPrice)
    if (submitted && checkIn && checkOut) {
      search.set('checkIn', checkIn)
      search.set('checkOut', checkOut)
    }
    return search
  }, [checkIn, checkOut, guests, maxPrice, submitted])
  const hotel = useQuery({ queryKey: ['hotel'], queryFn: api.hotel })
  return <>
    <section className="hero">
      <div className="hero-wash" />
      <div className="hero-content">
        <p className="eyebrow"><span className="eyebrow-line" /> YOUR CEBU ESCAPE, CONSIDERED</p>
        <h1>Somewhere<br />good <em>begins.</em></h1>
        <p className="hero-copy">A slower morning. A softer landing.<br />Find a stay that feels like yours.</p>
        <a href="#stays" className="button button-cream">Explore our rooms <span>↓</span></a>
      </div>
      <div className="hero-caption"><span>01 / THE ISLAND COLLECTION</span><span>{hotel.data?.name ?? 'CEBU, PHILIPPINES'}</span></div>
      <div className="hero-index">C E B U <span> / </span> 10°19′N</div>
    </section>
    <section className="search-wrap" aria-label="Find a room">
      <form className="search-bar" onSubmit={(event) => { event.preventDefault(); if (Boolean(checkIn) !== Boolean(checkOut) || (checkIn && checkOut && checkOut <= checkIn)) { setSearchError('Choose a check-in and a later check-out date.'); return }; setSearchError(''); setSubmitted(true) }}>
        <label><span>TRAVELING WITH</span><select value={guests} onChange={(e) => setGuests(e.target.value)}><option value="1">1 guest</option><option value="2">2 guests</option><option value="3">3 guests</option><option value="4">4 guests</option><option value="5">5+ guests</option></select></label>
        <div className="search-divider" />
        <label><span>CHECK IN</span><input type="date" min={cebuToday} value={checkIn} onChange={(e) => setCheckIn(e.target.value)} /></label>
        <div className="search-divider" />
        <label><span>CHECK OUT</span><input type="date" min={checkIn || cebuToday} value={checkOut} onChange={(e) => setCheckOut(e.target.value)} /></label>
        <div className="search-divider" />
        <label><span>MAXIMUM NIGHTLY RATE</span><select value={maxPrice} onChange={(e) => setMaxPrice(e.target.value)}><option value="">Any price</option><option value="2500">Up to ₱2,500</option><option value="4000">Up to ₱4,000</option><option value="7000">Up to ₱7,000</option></select></label>
        <button type="submit" className="search-submit">Find a room <span>↗</span></button>
      </form>
      {searchError ? <span className="search-note search-error" role="alert">{searchError}</span> : submitted && <span className="search-note">Filters applied to the room collection below.</span>}
    </section>
    <RoomCollection queryKey={params.toString()} searchParams={params} queryFn={() => api.rooms(params)} />
    <section className="story" id="about"><div className="story-label">A LITTLE MORE LOCAL <span>✳</span></div><p>Rooted in Cebu, made for the moments that make a trip <em>feel like yours.</em></p><span className="story-foot">LUXESTAY · CEBU, PHILIPPINES</span></section>
    <HotelLocation hotel={hotel.data} />
  </>
}

function HotelLocation({hotel}:{hotel?:Awaited<ReturnType<typeof api.hotel>>}){
  const hasCoordinates=hotel?.latitude!=null&&hotel.longitude!=null
  const point=hasCoordinates?`${hotel.latitude},${hotel.longitude}`:''
  return <section className="hotel-location section-wrap"><div><p className="eyebrow eyebrow-dark">FIND YOUR WAY HERE</p><h2>{hotel?.name??'Cebu, Philippines'}</h2><p>{hotel?.description??'Hotel information will appear here once the property profile is configured.'}</p>{hotel?.address&&<p className="hotel-address">{hotel.address}</p>}{hotel?.phone&&<p><a href={`tel:${hotel.phone}`}>{hotel.phone}</a></p>}{hotel?.email&&<p><a href={`mailto:${hotel.email}`}>{hotel.email}</a></p>}{hasCoordinates?<a className="hotel-directions" href={`https://www.google.com/maps/dir/?api=1&destination=${encodeURIComponent(point)}`} target="_blank" rel="noreferrer">Get directions ↗</a>:<small>Map coordinates have not been added yet.</small>}</div>{hasCoordinates&&<iframe className="hotel-map" title={`Map to ${hotel.name}`} loading="lazy" referrerPolicy="no-referrer-when-downgrade" src={`https://www.google.com/maps?q=${encodeURIComponent(point)}&output=embed`} />}</section>
}

function RoomCollection({ queryKey, searchParams, queryFn }: { queryKey: string; searchParams: URLSearchParams; queryFn: () => Promise<Awaited<ReturnType<typeof api.rooms>>> }) {
  const rooms = useQuery({ queryKey: ['rooms', queryKey], queryFn })
  return <section className="collection section-wrap" id="stays">
    <div className="section-heading"><div><p className="eyebrow eyebrow-dark"><span className="eyebrow-line" /> THE COLLECTION</p><h2>Rooms to come <em>home to.</em></h2></div><span className="collection-count">{rooms.data ? `${String(rooms.data.length).padStart(2, '0')} ROOMS` : 'CEBU, PHILIPPINES'}</span></div>
    {rooms.isPending ? <div className="state-card">Finding your stay…</div> : rooms.isError ? <div className="state-card state-error"><strong>We can’t reach the room catalog right now.</strong><span>{rooms.error.message}. Start the API and try again.</span></div> : rooms.data.length === 0 ? <div className="empty-state"><div className="empty-icon">✳</div><div><p className="eyebrow eyebrow-dark">THE NEXT CHAPTER IS TAKING SHAPE</p><h3>Rooms are being prepared.</h3><p>Our Cebu room details and availability will appear here once the hotel adds them. No sample rooms or dates are shown as real inventory.</p></div></div> : <div className="room-grid">{rooms.data.map((room, i) => <RoomCard key={room.id} room={room} index={i} searchParams={searchParams} />)}</div>}
  </section>
}

function RoomCard({ room, index, searchParams }: { room: Awaited<ReturnType<typeof api.rooms>>[number]; index: number; searchParams: URLSearchParams }) {
  const image = room.images[0]
  return <article className="room-card"><Link to={`/rooms/${room.slug}${searchParams.toString() ? `?${searchParams.toString()}` : ''}`} className={`room-photo room-photo-${index % 3}`}>
    {image ? <img src={image.url} alt={image.altText} loading="lazy" /> : <div className="photo-placeholder"><span>✳</span><small>ROOM {String(index + 1).padStart(2, '0')}</small></div>}
    <span className="photo-arrow">↗</span></Link>
    <div className="room-card-top"><h3>{room.name}</h3><span className="room-capacity" aria-label={`Fits up to ${room.maxGuests} guests`}><span aria-hidden="true">{Array.from({length:Math.min(room.maxGuests,10)}).map((_,person)=><span key={person}>♙</span>)}</span><small>UP TO {room.maxGuests}</small></span></div>
    <p className="room-description">{room.description}</p>
    <div className="room-meta"><span>{room.beds.map((bed) => `${bed.count} ${bed.size.toLowerCase()} bed${bed.count > 1 ? 's' : ''}`).join(' · ') || 'Bed details coming soon'}</span><span>{php.format(room.pricePerNight)} <small>/ NIGHT</small></span></div>
    {!!room.amenities?.length&&<ul className="room-amenities" aria-label="Room amenities">{room.amenities.slice(0,6).map((amenity)=><li key={amenity}>{amenity}</li>)}</ul>}
  </article>
}

export function RoomDetail() {
  const { slug = '' } = useParams()
  const location = useLocation()
  const room = useQuery({ queryKey: ['room', slug], queryFn: () => api.room(slug) })
  const todayValue = toHotelDate(new Date())
  const requestedCheckIn = new URLSearchParams(location.search).get('checkIn')
  const calendarStart = isHotelDate(requestedCheckIn) && requestedCheckIn >= todayValue ? requestedCheckIn : todayValue
  const [month, setMonth] = useState(() => hotelDateToUtc(calendarStart.slice(0, 7) + '-01'))
  const today = hotelDateToUtc(todayValue)
  const monthStart = new Date(Date.UTC(month.getUTCFullYear(), month.getUTCMonth(), 1))
  const availabilityStart = monthStart < today ? today : monthStart
  const from = toHotelDate(availabilityStart)
  const next = new Date(Date.UTC(month.getUTCFullYear(), month.getUTCMonth() + 1, 1))
  const to = toHotelDate(next)
  const availability = useQuery({ queryKey: ['availability', slug, from, to], queryFn: () => api.availability(slug, from, to), enabled: Boolean(slug) })
  const startOffset = new Date(Date.UTC(month.getUTCFullYear(), month.getUTCMonth(), 1)).getUTCDay()
  const daysInMonth = new Date(Date.UTC(month.getUTCFullYear(), month.getUTCMonth() + 1, 0)).getUTCDate()
  const statuses = new Map(availability.data?.days.map((day) => [day.date, day.available]) ?? [])
  return <main className="detail-page"><Link to="/#stays" className="back-link">← BACK TO THE COLLECTION</Link>
    {room.isPending ? <div className="state-card">Loading room details…</div> : room.isError ? <div className="state-card state-error">{room.error.message}</div> : <>
      <div className="detail-head"><div><p className="eyebrow eyebrow-dark">ROOM DETAILS</p><h1>{room.data.name}</h1></div><span className="detail-price">{php.format(room.data.pricePerNight)} <small>/ NIGHT</small></span></div>
      {room.data.images.length > 0 ? <div className="detail-gallery">{room.data.images.slice(0, 3).map((image) => <img key={image.url} src={image.url} alt={image.altText} />)}</div> : <div className="detail-placeholder">✳ <span>YOUR ROOM GALLERY</span></div>}
      <div className="detail-columns"><div><p className="detail-description">{room.data.description}</p><div className="detail-facts"><span aria-label={`Fits up to ${room.data.maxGuests} guests`}>♙ <strong>{room.data.maxGuests}</strong> guests</span>{room.data.beds.map((bed) => <span key={`${bed.size}-${bed.count}`}>{bed.illustrationUrl?<img className="bed-illustration" src={bed.illustrationUrl} alt={`${bed.size.toLowerCase()} bed`} loading="lazy"/>:'▱'} <strong>{bed.count}</strong> {bed.size.toLowerCase()} bed</span>)}</div>{!!room.data.amenities?.length&&<div className="detail-amenities"><p className="eyebrow eyebrow-dark">ROOM AMENITIES</p><ul>{room.data.amenities.map(a=><li key={a}>{a}</li>)}</ul></div>}<Link className="button detail-book" to={`/book/${room.data.slug}${location.search}`}>Continue to booking <span>↗</span></Link></div>
    <section className="calendar-card" aria-label="Availability calendar"><div className="calendar-title"><div><p className="eyebrow eyebrow-dark">PLAN YOUR STAY</p><h2>Availability</h2></div><div className="calendar-arrows"><button aria-label="Previous month" disabled={monthStart <= new Date(Date.UTC(today.getUTCFullYear(), today.getUTCMonth(), 1))} onClick={() => setMonth(new Date(Date.UTC(month.getUTCFullYear(), month.getUTCMonth() - 1, 1)))}>←</button><button aria-label="Next month" onClick={() => setMonth(new Date(Date.UTC(month.getUTCFullYear(), month.getUTCMonth() + 1, 1)))}>→</button></div></div><div className="calendar-month">{month.toLocaleDateString('en-US', { timeZone: 'UTC', month: 'long', year: 'numeric' })}</div><div className="calendar-grid">{['S','M','T','W','T','F','S'].map((day, index) => <span key={`${day}${index}`} className="weekday">{day}</span>)}{Array.from({ length: startOffset }, (_, i) => <span key={`blank-${i}`} />)}{Array.from({ length: daysInMonth }, (_, i) => { const date = `${month.getUTCFullYear()}-${String(month.getUTCMonth() + 1).padStart(2, '0')}-${String(i + 1).padStart(2, '0')}`; const available = date < toHotelDate(new Date()) ? false : statuses.get(date); return <span className={`calendar-day ${available === false ? 'unavailable' : ''} ${available === undefined ? 'unknown' : ''}`} key={date} title={available === undefined ? 'Availability not loaded' : available ? 'Available' : 'Unavailable'}>{i + 1}</span> })}</div><div className="calendar-legend"><span><i className="legend-available" /> Available</span><span><i className="legend-unavailable" /> Unavailable</span></div>{availability.isError && <p className="calendar-error">Calendar unavailable: {availability.error.message}</p>}<p className="calendar-note">Dates shown are nightly availability. Your full stay is rechecked before booking.</p></section></div>
    </>}
  </main>
}


export function BookingPage() {
  const { slug = '' } = useParams()
  const location = useLocation()
  const navigate = useNavigate()
  const room = useQuery({ queryKey: ['room', slug], queryFn: () => api.room(slug) })
  const search = new URLSearchParams(location.search)
  const requestedCheckIn = search.get('checkIn')
  const requestedCheckOut = search.get('checkOut')
  const today = toHotelDate(new Date())
  const tomorrow = addHotelDays(today, 1)
  const defaultCheckIn = isHotelDate(requestedCheckIn) && requestedCheckIn >= today ? requestedCheckIn : tomorrow
  const defaultCheckOut = isHotelDate(requestedCheckOut) && requestedCheckOut > defaultCheckIn ? requestedCheckOut : addHotelDays(defaultCheckIn, 1)
  const requestedGuests = Number(search.get('guests'))
  const initialGuests = Number.isInteger(requestedGuests) && requestedGuests >= 1 && requestedGuests <= 20 ? requestedGuests : 1
  const [form, setForm] = useState<BookingCreate>({ roomSlug: slug, checkIn: defaultCheckIn, checkOut: defaultCheckOut, guests: initialGuests, guestName: '', guestEmail: '', guestPhone: '', expectedTotal: 0, paymentMethod: 'GCASH', privacyAccepted: false, termsAccepted: false })
  const quote = useQuery({ queryKey: ['booking-quote', slug, form.checkIn, form.checkOut, form.guests], queryFn: () => api.bookingQuote(slug, form.checkIn, form.checkOut, form.guests), enabled: Boolean(form.checkIn && form.checkOut && form.guests) })
  const submission = { ...form, expectedTotal: quote.data?.totalAmount ?? 0 }
  const keyRef = useRef({ fingerprint: '', key: '' })
  const mutation = useMutation({ mutationFn: ({ data, key }: { data: BookingCreate; key: string }) => api.createBooking(data, key) })
  const fingerprint = JSON.stringify(submission)
  const update = <K extends keyof BookingCreate>(field: K, value: BookingCreate[K]) => setForm((current) => ({ ...current, [field]: value }))
  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (keyRef.current.fingerprint !== fingerprint) keyRef.current = { fingerprint, key: crypto.randomUUID() }
    try {
      const result = await mutation.mutateAsync({ data: submission, key: keyRef.current.key })
      const params = new URLSearchParams({ reference: result.reference })
      if (form.paymentMethod !== 'CASH' && result.checkoutUrl) window.location.assign(result.checkoutUrl)
      else navigate(`/payment-result?${params.toString()}#token=${encodeURIComponent(result.statusAccessToken)}`)
    } catch { /* The error is rendered beside the form; the same key is retained for a safe retry. */ }
  }
  return <main className="detail-page booking-page"><Link to={`/rooms/${slug}`} className="back-link">← BACK TO ROOM DETAILS</Link>
    {room.isPending ? <div className="state-card">Loading your room…</div> : room.isError ? <div className="state-card state-error">{room.error.message}</div> : <>
      <div className="detail-head"><div><p className="eyebrow eyebrow-dark">YOUR CEBU STAY</p><h1>Make it yours.</h1></div><span className="detail-price">{php.format(room.data.pricePerNight)} <small>/ NIGHT</small></span></div>
      <div className="booking-layout"><form className="booking-form" onSubmit={submit}>
        <section className="form-section"><p className="eyebrow eyebrow-dark">01 / YOUR DATES</p><div className="booking-fields"><label>Check-in<input required type="date" min={toHotelDate(new Date())} value={form.checkIn} onChange={(e) => update('checkIn', e.target.value)} /></label><label>Check-out<input required type="date" min={form.checkIn || toHotelDate(new Date())} value={form.checkOut} onChange={(e) => update('checkOut', e.target.value)} /></label><label>Guests<select value={form.guests} onChange={(e) => update('guests', Number(e.target.value))}>{Array.from({ length: room.data.maxGuests }, (_, i) => <option key={i + 1} value={i + 1}>{i + 1} guest{i ? 's' : ''}</option>)}</select></label></div></section>
        <section className="form-section"><p className="eyebrow eyebrow-dark">02 / YOUR DETAILS</p><div className="booking-fields guest-fields"><label>Full name<input required maxLength={160} autoComplete="name" value={form.guestName} onChange={(e) => update('guestName', e.target.value)} placeholder="Name on the reservation" /></label><label>Email address<input required type="email" maxLength={254} autoComplete="email" value={form.guestEmail} onChange={(e) => update('guestEmail', e.target.value)} placeholder="you@example.com" /></label><label>Mobile number<input required type="tel" maxLength={25} autoComplete="tel" value={form.guestPhone} onChange={(e) => update('guestPhone', e.target.value)} placeholder="+63 9XX XXX XXXX" /></label></div></section>
        <section className="form-section"><p className="eyebrow eyebrow-dark">03 / PAYMENT</p><div className="payment-options">{paymentChoices.map((choice)=><label key={choice.method} className={`payment-option ${form.paymentMethod===choice.method?'selected':''}`}><input type="radio" name="payment" checked={form.paymentMethod===choice.method} onChange={()=>update('paymentMethod',choice.method)}/><span className={`payment-symbol ${choice.method==='CASH'?'cash-symbol':''}`}>{choice.symbol}</span><span><strong>{choice.label}</strong><small>{choice.method==='CASH'?'Temporary hold while staff confirm payment':'Secure checkout powered by PayMongo'}</small></span><span className="radio-dot"/></label>)}</div></section>
        <section className="form-section consent-section"><label className="consent"><input required type="checkbox" checked={form.privacyAccepted} onChange={(e) => update('privacyAccepted', e.target.checked)} /><span>I agree to the <Link to="/privacy">privacy notice</Link>. My contact details will be used to manage this reservation.</span></label><label className="consent"><input required type="checkbox" checked={form.termsAccepted} onChange={(e) => update('termsAccepted', e.target.checked)} /><span>I accept the booking terms and the cancellation and rescheduling policy shown here.</span></label></section>
        {quote.isError && <div role="alert" className="form-error">{quote.error.message}</div>}{mutation.isError && <div role="alert" className="form-error">{mutation.error.message}</div>}
        <button className="booking-submit" disabled={mutation.isPending || !quote.data?.available || quote.isFetching || !form.privacyAccepted || !form.termsAccepted}>{mutation.isPending ? 'Preparing your reservation…' : quote.isFetching ? 'Checking availability…' : form.paymentMethod === 'CASH' ? 'Place a cash reservation hold' : `Continue to secure ${paymentChoices.find(choice => choice.method === form.paymentMethod)?.label} checkout`} <span>↗</span></button>
      </form><aside className="booking-summary"><p className="eyebrow eyebrow-dark">YOUR STAY, SO FAR</p><h2>{room.data.name}</h2><div className="summary-dates"><span>{form.checkIn || 'Choose check-in'}</span><span>→</span><span>{form.checkOut || 'Choose check-out'}</span></div><div className="summary-row"><span>{quote.data ? `${quote.data.nights} night${quote.data.nights === 1 ? '' : 's'} × ${php.format(quote.data.pricePerNight)}` : 'Nightly rate'}</span><strong>{php.format(room.data.pricePerNight)} <small>/ NIGHT</small></strong></div><div className="summary-row"><span>Guests</span><strong>{form.guests}</strong></div><div className="summary-total"><span>Final total</span><strong>{quote.isFetching ? 'Checking…' : quote.data ? php.format(quote.data.totalAmount) : 'Choose available dates'}</strong></div>{quote.data && !quote.data.available && <p className="form-error">These dates are unavailable. Please choose another stay.</p>}<p className="summary-note">The server provides this quote and rechecks availability before creating a hold. Online payment is confirmed only by the signed payment webhook.</p><div className="policy-box"><p className="eyebrow eyebrow-dark">CANCELLATION POLICY</p><p>7+ days before arrival: 100% refund. 3–6 days: 50% refund. Under 3 days: deposit forfeited, remaining balance refunded. No-show: no refund.</p><small>Default policy from the project brief; hotel staff must confirm it before accepting real bookings.</small></div>{form.paymentMethod === 'CASH' && <p className="cash-note">Cash bookings remain pending and are not confirmed until hotel staff verifies payment. The exact expiry is shown on the confirmation page.</p>}</aside></div>
    </>}
  </main>
}

function PaymentResultPage() {
  const location = useLocation()
  const params = new URLSearchParams(location.search)
  const fragment = new URLSearchParams(location.hash.replace(/^#/, ''))
  const reference = params.get('reference') ?? ''
  const token = fragment.get('token') ?? ''
  const cancelled = params.get('cancelled') === 'true'
  const status = useQuery({ queryKey: ['booking-status', reference, token], queryFn: () => api.bookingStatus(reference, token), enabled: Boolean(reference && token), refetchInterval: (query) => query.state.data?.bookingStatus === 'PENDING' ? 3000 : false })
  const data = status.data as BookingStatus | undefined
  return <main className="result-page"><div className="result-icon">{data?.bookingStatus === 'CONFIRMED' ? '✓' : '✳'}</div><p className="eyebrow eyebrow-dark">{data?.bookingStatus === 'CONFIRMED' ? 'YOUR DATES ARE RESERVED' : 'RESERVATION STATUS'}</p><h1>{!reference || !token ? 'Booking link is incomplete.' : data?.bookingStatus === 'CONFIRMED' ? 'You’re all set.' : data?.bookingStatus === 'EXPIRED' ? 'This hold has expired.' : cancelled ? 'Checkout wasn’t completed.' : status.isError ? 'We can’t check this booking yet.' : 'We’re confirming your payment.'}</h1>
    {status.isPending && reference && token && <p>Checking the reservation securely…</p>}{status.isError && <p>{status.error.message}</p>}{cancelled && data?.bookingStatus === 'PENDING' && <p>Your room remains on hold until {data.holdExpiresAt ? new Date(data.holdExpiresAt).toLocaleString() : 'the hold expires'}. Payment is not confirmed by the return page; only the verified PayMongo webhook confirms it.</p>}
    {data && <div className="result-summary"><div><span>Reference</span><strong>{data.reference}</strong></div><div><span>Room</span><strong>{data.roomName}</strong></div><div><span>Dates</span><strong>{data.checkIn} → {data.checkOut}</strong></div><div><span>Payment</span><strong>{data.paymentMethod} · {data.paymentStatus}</strong></div><div><span>Total</span><strong>{php.format(data.totalAmount)}</strong></div>{data.bookingStatus === 'PENDING' && <div><span>Hold expires</span><strong>{new Date(data.holdExpiresAt).toLocaleString()}</strong></div>}</div>}
    {data?.bookingStatus === 'PENDING' && <p className="result-hint">Keep this page open. Your booking only becomes confirmed after PayMongo’s signed webhook is processed{data.paymentMethod === 'CASH' ? ' or hotel staff confirms your cash payment' : ''}.</p>}
    <Link to="/" className="button result-button">Back to LuxeStay <span>↗</span></Link>
  </main>
}

function Footer() { return <footer className="footer"><Link className="brand" to="/"><span className="brand-mark">L</span><span>Luxe<span className="brand-light">Stay</span></span></Link><span>CEBU, PHILIPPINES · A STAY THAT STAYS WITH YOU</span><div className="footer-links"><Link to="/faq">FAQs</Link><Link to="/privacy">Privacy</Link><Link to="/support">Contact support</Link></div><span>© LUXESTAY</span></footer> }

export default function App() {
  useEffect(() => { void api.restoreSession().catch(() => undefined) }, [])
  return <><Header /><Routes><Route path="/" element={<Hero />} /><Route path="/rooms/:slug" element={<RoomDetail />} /><Route path="/book/:slug" element={<BookingPage />} /><Route path="/payment-result" element={<PaymentResultPage />} /><Route path="/my-bookings" element={<CustomerDashboard />} /><Route path="/admin" element={<AdminPage />} /><Route path="/support" element={<SupportPage />} /><Route path="/faq" element={<FaqPage />} /><Route path="/privacy" element={<PrivacyNoticePage />} /><Route path="/sign-in" element={<AuthPage />} /><Route path="/sign-up" element={<AuthPage />} /><Route path="/forgot-password" element={<AuthPage />} /><Route path="/forgot-email" element={<AuthPage />} /><Route path="/reset-password" element={<AuthPage />} /><Route path="/verify-email" element={<AuthPage />} /></Routes><Footer /></>
}
