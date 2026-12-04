import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api, getCurrentUser } from './api'

const php = new Intl.NumberFormat('en-PH', { style: 'currency', currency: 'PHP', maximumFractionDigits: 2 })
const manilaToday = () => {
  const parts = new Intl.DateTimeFormat('en', { timeZone: 'Asia/Manila', year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(new Date())
  const value = (type: string) => parts.find(part => part.type === type)?.value ?? ''
  return `${value('year')}-${value('month')}-${value('day')}`
}
const nextDate = (date: string) => {
  const value = new Date(`${date}T12:00:00`)
  value.setDate(value.getDate() + 1)
  return `${value.getFullYear()}-${String(value.getMonth() + 1).padStart(2, '0')}-${String(value.getDate()).padStart(2, '0')}`
}

export default function CustomerDashboard() {
  const currentUser = getCurrentUser()
  const [deletionOpen, setDeletionOpen] = useState(false)
  const [deletionEmail, setDeletionEmail] = useState('')
  const [deletionComplete, setDeletionComplete] = useState(false)
  const [cancelReference, setCancelReference] = useState('')
  const [rescheduleReference, setRescheduleReference] = useState('')
  const [reason, setReason] = useState('')
  const [newCheckIn, setNewCheckIn] = useState('')
  const [newCheckOut, setNewCheckOut] = useState('')
  const [earlyCheckoutReference, setEarlyCheckoutReference] = useState('')
  const [earlyCheckOut, setEarlyCheckOut] = useState('')
  const cache = useQueryClient()
  const bookings = useQuery({ queryKey: ['my-bookings'], queryFn: api.myBookings })
  const notifications = useQuery({ queryKey: ['my-notifications'], queryFn: api.myNotifications })
  const claim = useMutation({ mutationFn: api.claimBookings, onSuccess: () => cache.invalidateQueries({ queryKey: ['my-bookings'] }) })
  const cancelPreview = useQuery({ queryKey: ['cancel-preview', cancelReference], queryFn: () => api.cancellationPreview(cancelReference), enabled: Boolean(cancelReference) })
  const reschedulePreview = useQuery({ queryKey: ['reschedule-preview', rescheduleReference, newCheckIn, newCheckOut], queryFn: () => api.reschedulePreview(rescheduleReference, newCheckIn, newCheckOut), enabled: Boolean(rescheduleReference && newCheckIn && newCheckOut) })
  const earlyCheckoutPreview = useQuery({ queryKey: ['early-checkout-preview', earlyCheckoutReference, earlyCheckOut], queryFn: () => api.earlyCheckoutPreview(earlyCheckoutReference, earlyCheckOut), enabled: Boolean(earlyCheckoutReference && earlyCheckOut) })
  const cancel = useMutation({ mutationFn: () => api.cancelBooking(cancelReference, reason), onSuccess: () => { setCancelReference(''); setReason(''); void cache.invalidateQueries({ queryKey: ['my-bookings'] }) } })
  const reschedule = useMutation({ mutationFn: () => api.rescheduleBooking(rescheduleReference, newCheckIn, newCheckOut), onSuccess: (result) => { setRescheduleReference(''); if(result.checkoutUrl){window.location.assign(result.checkoutUrl);return} void cache.invalidateQueries({ queryKey: ['my-bookings'] }) } })
  const earlyCheckout = useMutation({ mutationFn: () => api.earlyCheckout(earlyCheckoutReference, earlyCheckOut), onSuccess: () => { setEarlyCheckoutReference(''); setEarlyCheckOut(''); void cache.invalidateQueries({ queryKey: ['my-bookings'] }) } })
  const receipt = useMutation({ mutationFn: api.downloadReceipt })
  const markNotificationRead = useMutation({ mutationFn: api.markNotificationRead, onSuccess: () => cache.invalidateQueries({ queryKey: ['my-notifications'] }) })
  const deleteAccount = useMutation({ mutationFn: () => api.deleteAccount(deletionEmail), onSuccess: () => { cache.clear(); setDeletionComplete(true) } })

  if (deletionComplete) return <main className="detail-page dashboard-page"><section className="state-card"><p className="eyebrow eyebrow-dark">PRIVACY REQUEST COMPLETE</p><h1>Your account was deleted.</h1><p>Past booking and payment records required for hotel operations remain without your contact details.</p><Link to="/" className="button result-button">Return to LuxeStay ↗</Link></section></main>

  return <main className="detail-page dashboard-page">
    <p className="eyebrow eyebrow-dark">YOUR LUXESTAY ACCOUNT</p>
    <div className="dashboard-heading"><div><h1>My bookings</h1><p>Reservations linked to your verified email address.</p></div><button className="button dashboard-claim" disabled={claim.isPending} onClick={() => claim.mutate()}>{claim.isPending ? 'Checking…' : 'Find my bookings'} ↗</button></div>
    {notifications.isError ? <p className="state-card">Stay updates are temporarily unavailable.</p> : notifications.data && notifications.data.length > 0 && <section className="customer-notifications" aria-label="Stay updates"><div className="customer-notifications-heading"><h2>Stay updates</h2><span>{notifications.data.filter(item => !item.readAt).length} unread</span></div>{notifications.data.slice(0, 8).map(item => <article className={`customer-notification ${item.readAt ? '' : 'is-unread'}`} key={item.id}><div><strong>{item.title}</strong><p>{item.message}</p><time dateTime={item.createdAt}>{new Date(item.createdAt).toLocaleString('en-PH', { dateStyle: 'medium', timeStyle: 'short' })}</time></div>{!item.readAt && <button type="button" disabled={markNotificationRead.isPending} onClick={() => markNotificationRead.mutate(item.id)}>Mark read</button>}</article>)}</section>}
    {currentUser?.role === 'CUSTOMER' && <section className="privacy-account-panel"><button type="button" className="privacy-account-toggle" aria-expanded={deletionOpen} onClick={() => setDeletionOpen(open => !open)}>{deletionOpen ? 'Close account options' : 'Privacy & account deletion'}</button>{deletionOpen && <div><h2>Delete your account</h2><p>This permanently removes your sign-in and contact details, deletes support conversations, and anonymizes past reservation contact details. Booking and payment records needed for hotel operations remain without your contact information. Active bookings, payment or refund processing, date changes, and open support requests must be resolved first.</p><form onSubmit={event => { event.preventDefault(); deleteAccount.mutate() }}><label>Type your account email to confirm<input type="email" required autoComplete="email" value={deletionEmail} onChange={event => setDeletionEmail(event.target.value)} /></label><button className="privacy-delete-button" disabled={deleteAccount.isPending}>{deleteAccount.isPending ? 'Deleting account…' : 'Permanently delete account'}</button></form>{deleteAccount.isError && <p className="form-error" role="alert">{deleteAccount.error.message}</p>}</div>}</section>}
    {claim.isError && <p className="form-error">{claim.error.message}</p>}{claim.data && <p className="auth-message">{claim.data.claimedCount ? `${claim.data.claimedCount} reservation${claim.data.claimedCount === 1 ? '' : 's'} linked.` : 'No unlinked reservations were found.'}</p>}
    {cancel.isError && <p className="form-error">{cancel.error.message}</p>}{cancel.data && <p className="auth-message">{cancel.data.message}</p>}{reschedule.isError && <p className="form-error">{reschedule.error.message}</p>}{reschedule.data && <p className="auth-message">{reschedule.data.message}</p>}{earlyCheckout.isError && <p className="form-error">{earlyCheckout.error.message}</p>}{earlyCheckout.data && <p className="auth-message">{earlyCheckout.data.message}</p>}{receipt.isError && <p className="form-error">{receipt.error.message}</p>}
    {bookings.isPending ? <div className="state-card">Loading your reservations…</div> : bookings.isError ? <div className="state-card state-error"><strong>Please sign in to view your bookings.</strong><span>{bookings.error.message}</span><Link className="button result-button" to="/sign-in">Sign in ↗</Link></div> : bookings.data.length === 0 ? <div className="empty-state dashboard-empty"><div className="empty-icon">✳</div><div><p className="eyebrow eyebrow-dark">YOUR NEXT CEBU STAY</p><h3>No bookings yet.</h3><p>Bookings made with your verified email will appear here. You can link past reservations using “Find my bookings.”</p><Link to="/#stays" className="button result-button">Explore rooms ↗</Link></div></div> : <div className="dashboard-bookings">{bookings.data.map((booking) => {
      const canCancel = ['PENDING', 'CONFIRMED', 'RESCHEDULED'].includes(booking.bookingStatus)
      const canReschedule = ['CONFIRMED', 'RESCHEDULED'].includes(booking.bookingStatus)
      const todayInManila = manilaToday()
      const firstAllowedCheckout = booking.checkIn < todayInManila ? todayInManila : nextDate(booking.checkIn)
      const canShorten = canReschedule && booking.checkIn <= todayInManila && booking.checkOut > firstAllowedCheckout
      const canReceipt = ['PAID', 'PARTIALLY_REFUNDED', 'REFUNDED', 'REFUND_PENDING'].includes(booking.paymentStatus)
      return <article className="dashboard-booking" key={booking.reference}>
        <div className="dashboard-booking-top"><div><p className="eyebrow eyebrow-dark">{booking.reference}</p><h2>{booking.roomName}</h2></div><span className={`booking-status status-${booking.bookingStatus.toLowerCase()}`}>{booking.bookingStatus}</span></div>
        {booking.rescheduleCheckoutUrl&&<div className="reschedule-pending"><strong>Date change payment pending</strong><span>{booking.proposedCheckIn} to {booking.proposedCheckOut} · {php.format(booking.amountDue??0)} difference</span><a href={booking.rescheduleCheckoutUrl}>Resume GCash checkout ↗</a><small>Your current reservation remains active until payment is confirmed.</small></div>}
        <div className="dashboard-booking-details"><span>DATES<strong>{booking.checkIn} → {booking.checkOut}</strong></span><span>PAYMENT<strong>{booking.paymentMethod} · {booking.paymentStatus}</strong></span><span>TOTAL<strong>{php.format(booking.totalAmount)}</strong></span></div>
        {booking.refundedAmount > 0 && <p className="dashboard-refund">Refunded {php.format(booking.refundedAmount)}</p>}
        {booking.roomNumber && <p className="dashboard-room">ROOM NUMBER <strong>{booking.roomNumber}</strong></p>}
        {booking.accessCode && <p className="dashboard-code">ACCESS CODE <strong>{booking.accessCode}</strong><small>Valid only during your confirmed stay. Keep this code private.</small></p>}
        <div className="dashboard-actions">{canReceipt && <button onClick={() => receipt.mutate(booking.reference)} disabled={receipt.isPending}>Download receipt PDF</button>}{canReschedule && <button onClick={() => { setCancelReference(''); setEarlyCheckoutReference(''); setRescheduleReference(rescheduleReference === booking.reference ? '' : booking.reference); setNewCheckIn(booking.checkIn); setNewCheckOut(booking.checkOut) }}>Change dates</button>}{canShorten && <button onClick={() => { setCancelReference(''); setRescheduleReference(''); setEarlyCheckoutReference(earlyCheckoutReference === booking.reference ? '' : booking.reference); setEarlyCheckOut(firstAllowedCheckout) }}>Check out early</button>}{canCancel && <button onClick={() => { setRescheduleReference(''); setEarlyCheckoutReference(''); setCancelReference(cancelReference === booking.reference ? '' : booking.reference); setReason('') }}>Cancel booking</button>}</div>
        {cancelReference === booking.reference && <div className="cancel-preview"><p className="eyebrow eyebrow-dark">CANCELLATION SUMMARY</p>{cancelPreview.isPending ? <p>Calculating the policy refund…</p> : cancelPreview.isError ? <p role="alert">{cancelPreview.error.message}</p> : cancelPreview.data && <><p>{cancelPreview.data.explanation}</p><div><span>Refund</span><strong>{php.format(cancelPreview.data.refundAmount)}</strong></div><div><span>Not refunded</span><strong>{php.format(cancelPreview.data.nonRefundableAmount)}</strong></div><label>Reason (optional)<input maxLength={500} value={reason} onChange={(event) => setReason(event.target.value)} placeholder="Share why you are cancelling" /></label><button className="cancel-confirm" disabled={cancel.isPending} onClick={() => cancel.mutate()}>{cancel.isPending ? 'Cancelling…' : 'Confirm cancellation'}</button></>}</div>}
        {rescheduleReference === booking.reference && <div className="cancel-preview"><p className="eyebrow eyebrow-dark">CHANGE YOUR DATES</p><div className="reschedule-fields"><label>Check-in<input type="date" value={newCheckIn} onChange={(event) => setNewCheckIn(event.target.value)} /></label><label>Check-out<input type="date" min={newCheckIn} value={newCheckOut} onChange={(event) => setNewCheckOut(event.target.value)} /></label></div>{reschedulePreview.isPending ? <p>Checking dates and price…</p> : reschedulePreview.isError ? <p role="alert">{reschedulePreview.error.message}</p> : reschedulePreview.data && <><p>{reschedulePreview.data.message}</p><div><span>Updated room total</span><strong>{php.format(reschedulePreview.data.newTotal)}</strong></div><div><span>Price change</span><strong>{php.format(reschedulePreview.data.priceDelta)}</strong></div>{reschedulePreview.data.priceDelta > 0 && <p>The additional difference will be paid by GCash. Your existing dates stay active until payment is confirmed.</p>}<button className="cancel-confirm" disabled={reschedule.isPending || !reschedulePreview.data.available} onClick={() => reschedule.mutate()}>{reschedule.isPending ? 'Preparing…' : reschedulePreview.data.priceDelta>0?'Continue to GCash payment':'Confirm new dates'}</button></>}</div>}
        {earlyCheckoutReference === booking.reference && <div className="cancel-preview"><p className="eyebrow eyebrow-dark">SHORTEN THIS STAY</p><label>New checkout date<input type="date" min={firstAllowedCheckout} max={booking.checkOut} value={earlyCheckOut} onChange={event => setEarlyCheckOut(event.target.value)} /></label>{earlyCheckoutPreview.isPending ? <p>Calculating unused nights and policy refund…</p> : earlyCheckoutPreview.isError ? <p role="alert">{earlyCheckoutPreview.error.message}</p> : earlyCheckoutPreview.data && <><p>{earlyCheckoutPreview.data.unusedNights} unused night{earlyCheckoutPreview.data.unusedNights === 1 ? '' : 's'} will be released for other guests.</p><div><span>Policy refund ({earlyCheckoutPreview.data.refundPercent}%)</span><strong>{php.format(earlyCheckoutPreview.data.refundAmount)}</strong></div>{earlyCheckoutPreview.data.refundAmount === 0 && <p>Unused nights are non-refundable under the current hotel policy.</p>}<button className="cancel-confirm" disabled={earlyCheckout.isPending} onClick={() => earlyCheckout.mutate()}>{earlyCheckout.isPending ? 'Updating your stay…' : 'Confirm early checkout'}</button></>}</div>}
      </article>
    })}</div>}
  </main>
}
