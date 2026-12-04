import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { BookingPage, Hero, RoomDetail } from './App'
import type { Room } from './api'

const room: Room = {
  id: 'room-1', slug: 'deluxe-queen', name: 'Deluxe Queen', description: 'A calm room for your Cebu stay.',
  maxGuests: 2, pricePerNight: 2500, images: [], beds: [{ bedType: 'QUEEN', size: 'QUEEN', count: 1 }],
}

function renderBookingPage(available: boolean, entry = '/book/deluxe-queen') {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const quote = {
    roomSlug: room.slug, roomName: room.name, checkIn: '2026-12-01', checkOut: '2026-12-03',
    guests: 1, nights: 2, pricePerNight: 2500, totalAmount: 5000, available,
  }
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.includes('/api/v1/rooms/deluxe-queen')) return Response.json(room)
    if (url.includes('/api/v1/bookings/quote')) return Response.json(quote)
    return new Response(null, { status: 404 })
  }))
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[entry]}>
        <Routes><Route path="/book/:slug" element={<BookingPage />} /></Routes>
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('booking review', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('shows the server-provided total and keeps payment disabled until consent', async () => {
    renderBookingPage(true)
    expect(await screen.findByText('₱5,000')).toBeInTheDocument()
    const submit = await screen.findByRole('button', { name: /continue to secure gcash checkout/i })
    expect(submit).toBeDisabled()
  })

  it('carries the searched dates and guest count into the booking form', async () => {
    renderBookingPage(true, '/book/deluxe-queen?checkIn=2099-01-02&checkOut=2099-01-05&guests=2')
    expect(await screen.findByLabelText('Check-in')).toHaveValue('2099-01-02')
    expect(screen.getByLabelText('Check-out')).toHaveValue('2099-01-05')
    expect(screen.getByLabelText('Guests')).toHaveValue('2')
  })

  it('prevents continuing when the server says the selected dates are unavailable', async () => {
    renderBookingPage(false)
    expect(await screen.findByText('These dates are unavailable. Please choose another stay.')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: /continue to secure gcash checkout/i })).toBeDisabled())
  })
})


function renderHero(rooms: Room[] = []) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  const hotel = { id: 'hotel-1', name: 'LuxeStay Cebu', description: '', address: null, latitude: null, longitude: null, phone: null, email: null, timezone: 'Asia/Manila' }
  const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
    const url = String(input)
    if (url.startsWith('/api/v1/hotel')) return Response.json(hotel)
    if (url.startsWith('/api/v1/rooms')) return Response.json(rooms)
    return new Response(null, { status: 404 })
  })
  vi.stubGlobal('fetch', fetchMock)
  const view = render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter><Hero /></MemoryRouter>
    </QueryClientProvider>,
  )
  return { ...view, fetchMock }
}

describe('searched stay calendar', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('opens the room availability calendar on the searched check-in month', async () => {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/availability?')) return Response.json({ roomSlug: room.slug, from: '2099-01-01', to: '2099-02-01', days: [] })
      if (url.includes('/api/v1/rooms/deluxe-queen')) return Response.json(room)
      return new Response(null, { status: 404 })
    }))
    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={['/rooms/deluxe-queen?checkIn=2099-01-02&checkOut=2099-01-04&guests=2']}>
          <Routes><Route path="/rooms/:slug" element={<RoomDetail />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    )

    expect(await screen.findByText('January 2099')).toBeInTheDocument()
  })

  it('marks available and unavailable nights separately in the calendar', async () => {
    const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
    vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input)
      if (url.includes('/availability?')) return Response.json({
        roomSlug: room.slug,
        from: '2099-01-01',
        to: '2099-02-01',
        days: [
          { date: '2099-01-02', available: true },
          { date: '2099-01-03', available: false },
        ],
      })
      if (url.includes('/api/v1/rooms/deluxe-queen')) return Response.json(room)
      return new Response(null, { status: 404 })
    }))

    render(
      <QueryClientProvider client={queryClient}>
        <MemoryRouter initialEntries={['/rooms/deluxe-queen?checkIn=2099-01-02&checkOut=2099-01-04']}>
          <Routes><Route path="/rooms/:slug" element={<RoomDetail />} /></Routes>
        </MemoryRouter>
      </QueryClientProvider>,
    )

    const availableNight = await screen.findByTitle('Available')
    const unavailableNight = await screen.findByTitle('Unavailable')
    expect(availableNight).toHaveClass('calendar-day')
    expect(unavailableNight).toHaveClass('calendar-day', 'unavailable')
  })
})

describe('room search dates', () => {
  beforeEach(() => vi.restoreAllMocks())

  it('sends a valid check-in and checkout range to the room catalog', async () => {
    const { fetchMock } = renderHero()
    fireEvent.change(screen.getByLabelText('CHECK IN'), { target: { value: '2099-01-02' } })
    fireEvent.change(screen.getByLabelText('CHECK OUT'), { target: { value: '2099-01-04' } })
    fireEvent.click(screen.getByRole('button', { name: /find a room/i }))

    await waitFor(() => expect(fetchMock.mock.calls.some(([input]) =>
      String(input).includes('/api/v1/rooms?guests=2&checkIn=2099-01-02&checkOut=2099-01-04'),
    )).toBe(true))
  })

  it('keeps the selected stay in the room link', async () => {
    const { container } = renderHero([room])
    fireEvent.change(screen.getByLabelText('CHECK IN'), { target: { value: '2099-01-02' } })
    fireEvent.change(screen.getByLabelText('CHECK OUT'), { target: { value: '2099-01-04' } })
    fireEvent.click(screen.getByRole('button', { name: /find a room/i }))

    await waitFor(() => expect(container.querySelector('a.room-photo')?.getAttribute('href'))
      .toBe('/rooms/deluxe-queen?guests=2&checkIn=2099-01-02&checkOut=2099-01-04'))
  })

  it('rejects an invalid date range before querying the catalog', async () => {
    const { fetchMock } = renderHero()
    fireEvent.change(screen.getByLabelText('CHECK IN'), { target: { value: '2099-01-04' } })
    fireEvent.change(screen.getByLabelText('CHECK OUT'), { target: { value: '2099-01-04' } })
    fireEvent.click(screen.getByRole('button', { name: /find a room/i }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Choose a check-in and a later check-out date.')
    expect(fetchMock.mock.calls.some(([input]) => String(input).includes('checkIn=2099-01-04'))).toBe(false)
  })
})
