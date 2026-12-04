export type RoomImage = { url: string; altText: string; sortOrder: number }
export type BedConfiguration = { bedType: string; size: string; count: number; illustrationUrl?: string | null }
export type Room = {
  id: string; slug: string; name: string; description: string; maxGuests: number
  pricePerNight: number; images: RoomImage[]; beds: BedConfiguration[]; amenities?: string[]; available?: boolean
}
export type Hotel = {
  id: string; name: string; description: string; address: string | null
  latitude: number | null; longitude: number | null; phone: string | null; email: string | null; timezone: string
}
export type Availability = {
  roomSlug: string; from: string; to: string; days: { date: string; available: boolean }[]
}
export type BookingCreate = {
  roomSlug: string; checkIn: string; checkOut: string; guests: number; guestName: string
  guestEmail: string; guestPhone: string; expectedTotal: number; paymentMethod: 'GCASH' | 'MAYA' | 'GRABPAY' | 'CARD' | 'CASH'; privacyAccepted: boolean; termsAccepted: boolean
}
export type BookingQuote = { roomSlug: string; roomName: string; checkIn: string; checkOut: string; guests: number; nights: number; pricePerNight: number; totalAmount: number; available: boolean }
export type BookingStart = {
  reference: string; bookingStatus: string; paymentStatus: string; paymentMethod: string; roomName: string
  checkIn: string; checkOut: string; guests: number; nights: number; pricePerNight: number; totalAmount: number
  holdExpiresAt: string; checkoutUrl: string | null; statusAccessToken: string
}
export type BookingStatus = Omit<BookingStart, 'nights' | 'pricePerNight' | 'checkoutUrl' | 'statusAccessToken'>

export type AuthUser = { id: string; email: string; role: 'CUSTOMER' | 'STAFF' | 'ADMIN'; emailVerified: boolean }
export type AuthSession = { accessToken: string; expiresAt: string; user: AuthUser }
export type CustomerBooking = {
  reference: string; bookingStatus: string; paymentMethod: string; paymentStatus: string; roomName: string
  checkIn: string; checkOut: string; totalAmount: number; roomNumber: string | null; accessCode: string | null; refundedAmount: number
  rescheduleCheckoutUrl: string | null; proposedCheckIn: string | null; proposedCheckOut: string | null; amountDue: number | null
}
export type CustomerNotification = { id: string; bookingId: string; template: string; title: string; message: string; createdAt: string; readAt: string | null }
let activeAccessToken: string | null = null
let activeUser: AuthUser | null = null
export function getCurrentUser() { return activeUser }
function setSession(session: AuthSession) {
  activeAccessToken = session.accessToken; activeUser = session.user
  if (typeof window !== 'undefined') window.dispatchEvent(new Event('luxestay-auth'))
}
export function setAccessToken(token: string | null) {
  activeAccessToken = token
  if (!token) activeUser = null
  if (typeof window !== 'undefined') window.dispatchEvent(new Event('luxestay-auth'))
}

async function request<T>(path: string, init?: RequestInit): Promise<T> {
  const headers = new Headers(init?.headers)
  if (activeAccessToken) headers.set('Authorization', `Bearer ${activeAccessToken}`)
  const response = await fetch(path, { ...init, headers, credentials: 'include' })
  if (!response.ok) {
    const body = await response.json().catch(() => null) as { message?: string } | null
    throw new Error(body?.message ?? `Request failed (${response.status})`)
  }
  return response.json() as Promise<T>
}

export const api = {
  hotel: () => request<Hotel>('/api/v1/hotel'),
  rooms: (params = new URLSearchParams()) => request<Room[]>(`/api/v1/rooms?${params}`),
  room: (slug: string) => request<Room>(`/api/v1/rooms/${encodeURIComponent(slug)}`),
  availability: (slug: string, from: string, to: string) => request<Availability>(
    `/api/v1/rooms/${encodeURIComponent(slug)}/availability?from=${from}&to=${to}`,
  ),
  createBooking: async (body: BookingCreate, idempotencyKey: string) => {
    const response = await fetch('/api/v1/bookings', {
      method: 'POST', headers: { 'Content-Type': 'application/json', 'Idempotency-Key': idempotencyKey }, body: JSON.stringify(body),
    })
    if (!response.ok) {
      const error = await response.json().catch(() => null) as { message?: string } | null
      throw new Error(error?.message ?? `Booking could not be created (${response.status})`)
    }
    return response.json() as Promise<BookingStart>
  },
  bookingQuote: (roomSlug: string, checkIn: string, checkOut: string, guests: number) => request<BookingQuote>(
    `/api/v1/bookings/quote?roomSlug=${encodeURIComponent(roomSlug)}&checkIn=${checkIn}&checkOut=${checkOut}&guests=${guests}`,
  ),
  bookingStatus: (reference: string, token: string) => request<BookingStatus>(
    `/api/v1/bookings/${encodeURIComponent(reference)}/status`, { headers: { 'X-Booking-Token': token } },
  ),
  register: async (body: { email: string; password: string; phone: string }) => {
    const session = await request<AuthSession>('/api/v1/auth/register', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); setSession(session); return session
  },
  login: async (body: { email: string; password: string }) => {
    const session = await request<AuthSession>('/api/v1/auth/login', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) }); setSession(session); return session
  },
  googleLogin: async (idToken: string) => {
    const session = await request<AuthSession>('/api/v1/auth/google', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ idToken }) }); setSession(session); return session
  },
  restoreSession: async () => {
    const session = await request<AuthSession>('/api/v1/auth/refresh', { method: 'POST', headers: { 'X-LuxeStay-Auth': '1' } }); setSession(session); return session
  },
  logout: async () => { try { await request('/api/v1/auth/logout', { method: 'POST', headers: { 'X-LuxeStay-Auth': '1' } }) } finally { setAccessToken(null) } },
  forgotPassword: (email: string) => request<{ message: string }>('/api/v1/auth/forgot-password', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email }) }),
  verifyEmail: (token: string) => request<{ message: string }>('/api/v1/auth/verify-email', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ token }) }),
  resendVerification: (email: string) => request<{ message: string }>('/api/v1/auth/resend-verification', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email }) }),
  resetPassword: (token: string, newPassword: string) => request<{ message: string }>('/api/v1/auth/reset-password', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ token, newPassword }) }),
  startEmailRecovery: (phone: string) => request<{ challengeId: string; message: string }>('/api/v1/auth/forgot-email', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ phone }) }),
  verifyEmailRecovery: (challengeId: string, code: string) => request<{ maskedEmails: string[] }>('/api/v1/auth/forgot-email/verify', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ challengeId, code }) }),
  myBookings: () => request<CustomerBooking[]>('/api/v1/me/bookings'),
  myNotifications: () => request<CustomerNotification[]>('/api/v1/me/notifications'),
  markNotificationRead: (id: string) => request(`/api/v1/me/notifications/${encodeURIComponent(id)}/read`, { method: 'PATCH' }),
  claimBookings: () => request<{ claimedCount: number }>('/api/v1/me/bookings/claim', { method: 'POST' }),
  deleteAccount: async (confirmationEmail: string) => {
    const result = await request<{ message: string }>('/api/v1/me/account', { method: 'DELETE', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ confirmationEmail }) })
    setAccessToken(null)
    return result
  },
  cancellationPreview: (reference: string) => request<{ reference: string; refundAmount: number; nonRefundableAmount: number; explanation: string }>(`/api/v1/me/bookings/${encodeURIComponent(reference)}/cancellation-preview`),
  cancelBooking: (reference: string, reason: string) => request<{ reference: string; status: string; refundAmount: number; message: string }>(`/api/v1/me/bookings/${encodeURIComponent(reference)}/cancel`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ reason }) }),
  reschedulePreview: (reference: string, checkIn: string, checkOut: string) => request<{ reference: string; checkIn: string; checkOut: string; newTotal: number; priceDelta: number; available: boolean; message: string }>(`/api/v1/me/bookings/${encodeURIComponent(reference)}/reschedule-preview?checkIn=${checkIn}&checkOut=${checkOut}`),
  rescheduleBooking: (reference: string, checkIn: string, checkOut: string) => request<{ reference: string; checkIn: string; checkOut: string; oldTotal: number; newTotal: number; priceDelta: number; message: string; checkoutUrl: string | null }>(`/api/v1/me/bookings/${encodeURIComponent(reference)}/reschedule`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ checkIn, checkOut }) }),
  earlyCheckoutPreview: (reference: string, checkOut: string) => request<{ newCheckOut: string; unusedNights: number; refundAmount: number; refundPercent: number; nonRefundedPaidAmount: number }>(`/api/v1/me/bookings/${encodeURIComponent(reference)}/early-checkout-preview?checkOut=${encodeURIComponent(checkOut)}`),
  earlyCheckout: (reference: string, checkOut: string) => request<{ newCheckOut: string; unusedNights: number; refundAmount: number; message: string }>(`/api/v1/me/bookings/${encodeURIComponent(reference)}/early-checkout`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ checkOut }) }),
  downloadReceipt: async (reference: string) => {
    const headers = new Headers(); if (activeAccessToken) headers.set('Authorization', `Bearer ${activeAccessToken}`)
    const response = await fetch(`/api/v1/me/bookings/${encodeURIComponent(reference)}/receipt.pdf`, { headers, credentials: 'include' })
    if (!response.ok) throw new Error('Receipt could not be downloaded.')
    const blob = await response.blob(); const url = URL.createObjectURL(blob); const link = document.createElement('a'); link.href = url; link.download = `LuxeStay-${reference}.pdf`; link.click(); URL.revokeObjectURL(url)
  },
  adminRooms: () => request<Array<{id:string;slug:string;name:string;description:string;max_guests:number;price_per_night:number;active:boolean;active_units:number}>>('/api/v1/admin/rooms'),
  adminHotel: () => request<{id:string;name:string;description:string;address:string|null;latitude:number|null;longitude:number|null;phone:string|null;email:string|null}>('/api/v1/admin/hotel'),
  saveAdminHotel: (body:{name:string;description:string;address:string;latitude:number|null;longitude:number|null;phone:string;email:string},existing:boolean) => request(`/api/v1/admin/hotel`,{method:existing?'PUT':'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  adminPeakPolicies: () => request<Array<Record<string,unknown>>>('/api/v1/admin/policies/peak-season'),
  createPeakPolicy: (body:{name:string;startDate:string;endDate:string;minimumDaysBefore:number;refundPercent:number;retainedDeposit:number;active:boolean}) => request('/api/v1/admin/policies/peak-season',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  deletePeakPolicy: (id:string) => request(`/api/v1/admin/policies/peak-season/${id}`,{method:'DELETE'}),
  adminUnits: (roomId:string) => request<Array<{id:string;room_number:string;active:boolean}>>(`/api/v1/admin/rooms/${roomId}/units`),
  adminBlocks: () => request<Array<Record<string,unknown>>>('/api/v1/admin/blocks'),
  adminBookings: () => request<Array<Record<string,unknown>>>('/api/v1/admin/bookings'),
  staffPendingAccessCodes: () => request<Array<Record<string,unknown>>>('/api/v1/staff/access-codes/pending'),
  staffRevealAccessCode: (reference:string) => request<{reference:string;roomNumber:string;checkIn:string;checkOut:string;validFrom:string;expiresAt:string;accessCode:string}>(`/api/v1/staff/access-codes/${encodeURIComponent(reference)}`),
  staffMarkAccessCodeProvisioned: (reference:string) => request<{message:string}>(`/api/v1/staff/access-codes/${encodeURIComponent(reference)}/provisioned`,{method:'POST'}),
  staffPhysicalLockActions: () => request<Array<Record<string,unknown>>>('/api/v1/staff/access-codes/physical-actions'),
  staffRevealPhysicalLockAction: (id:string) => request<{id:string;reference:string;actionType:string;reason:string;roomNumber:string;validFrom:string;previousExpiresAt:string;targetExpiresAt:string;accessCode:string}>(`/api/v1/staff/access-codes/physical-actions/${encodeURIComponent(id)}`),
  staffCompletePhysicalLockAction: (id:string) => request<{message:string}>(`/api/v1/staff/access-codes/physical-actions/${encodeURIComponent(id)}/completed`,{method:'POST'}),
  staffCheckInArrivals: () => request<Array<Record<string,unknown>>>('/api/v1/staff/check-ins/arrivals'),
  staffCheckInGuest: (reference:string,documentType:string) => request<{reference:string;checkedIn:boolean;alreadyCheckedIn:boolean;message:string}>(`/api/v1/staff/check-ins/${encodeURIComponent(reference)}`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({documentType,identityConfirmed:true})}),
  adminRefunds: () => request<Array<Record<string,unknown>>>('/api/v1/admin/refunds'),
  adminTickets: () => request<Array<Record<string,unknown>>>('/api/v1/staff/support/tickets?status=ALL'),
  staffTicket: (id:string) => request<{ticket:Record<string,unknown>;messages:Array<Record<string,unknown>>}>(`/api/v1/staff/support/tickets/${id}`),
  replyTicket: (id:string,message:string) => request(`/api/v1/staff/support/tickets/${id}/reply`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({message})}),
  adminAudit: () => request<Array<Record<string,unknown>>>('/api/v1/admin/audit'),
  adminCancellationReport: () => request<{from:string;to:string;monthly:Array<Record<string,unknown>>;reasons:Array<Record<string,unknown>>}>('/api/v1/admin/reports/cancellations'),
  adminCancellationPolicies: () => request<Array<Record<string,unknown>>>('/api/v1/admin/policies/cancellation'),
  adminOperationalPolicy: () => request<{cash_hold_minutes:number;passcode_release_hours:number;early_checkout_refund_percent:number;hotel_check_in_time:string;hotel_check_out_time:string}>('/api/v1/admin/policies/operations'),
  updateAdminOperationalPolicy: (body:{cashHoldMinutes:number;passcodeReleaseHours:number;earlyCheckoutRefundPercent:number;hotelCheckInTime:string;hotelCheckOutTime:string}) => request('/api/v1/admin/policies/operations',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  adminReschedulePolicy: () => request<{minimum_days_before:number;free_changes:number}>('/api/v1/admin/policies/reschedule'),
  updateAdminReschedulePolicy: (body:{minimumDaysBefore:number;freeChanges:number}) => request('/api/v1/admin/policies/reschedule',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  updateCancellationPolicy: (id:string,body:{minimumDaysBefore:number;refundPercent:number;retainedDeposit:number;effectiveFrom:string;active:boolean}) => request(`/api/v1/admin/policies/cancellation/${id}`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  createAdminRoom: (body: {slug:string;name:string;description:string;maxGuests:number;pricePerNight:number;active:boolean}) => request('/api/v1/admin/rooms', {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  updateAdminRoom: (id:string,body: {slug:string;name:string;description:string;maxGuests:number;pricePerNight:number;active:boolean}) => request(`/api/v1/admin/rooms/${id}`, {method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  addRoomImage: (id:string,body:{imageUrl:string;altText:string;sortOrder:number}) => request(`/api/v1/admin/rooms/${id}/images`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  uploadRoomImage: (id:string,file:File,altText:string,sortOrder:number) => {
    const form=new FormData(); form.append('file',file); form.append('altText',altText); form.append('sortOrder',String(sortOrder))
    return request<{id:string;url:string;message:string}>(`/api/v1/admin/rooms/${id}/images/upload`,{method:'POST',body:form})
  },
  addRoomAmenity: (id:string,body:{name:string;sortOrder:number}) => request(`/api/v1/admin/rooms/${id}/amenities`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  addRoomBed: (id:string,body:{bedType:string;size:string;count:number;illustrationUrl?:string}) => request(`/api/v1/admin/rooms/${id}/beds`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
  addAdminUnit: (roomId:string,roomNumber:string) => request(`/api/v1/admin/rooms/${roomId}/units`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({roomNumber})}),
  blockAdminDates: (unitId:string,startDate:string,endDate:string,reason:string) => request('/api/v1/admin/units/'+unitId+'/blocks',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({startDate,endDate,reason})}),
  deleteAdminBlock: (id:string) => request(`/api/v1/admin/blocks/${id}`,{method:'DELETE'}),
  confirmCash: (reference:string) => request(`/api/v1/admin/bookings/${encodeURIComponent(reference)}/confirm-cash`,{method:'POST'}),
  adminCancelBooking: (reference:string,reason:string) => request(`/api/v1/admin/bookings/${encodeURIComponent(reference)}/cancel`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({reason})}),
  retryRefund: (id:string) => request(`/api/v1/admin/refunds/${id}/retry`,{method:'POST'}),
  markCashRefunded: (id:string,reason:string) => request(`/api/v1/admin/refunds/${id}/mark-cash-refunded`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({reason})}),
  adjustRefund: (id:string,amount:number,reason:string) => request(`/api/v1/admin/refunds/${id}/adjust`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({amount,reason})}),
  updateTicket: (id:string,status:string,priority:string) => request(`/api/v1/staff/support/tickets/${id}/status`,{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({status,priority})}),
  createSupportTicket: (body:{email:string;subject:string;message:string;bookingReference?:string}) => request<{ticketId:string;status:string}>('/api/v1/support/tickets',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}),
}
