const HOTEL_TIME_ZONE = 'Asia/Manila'

export function toHotelDate(date: Date): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: HOTEL_TIME_ZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(date)
  const year = parts.find(({ type }) => type === 'year')?.value
  const month = parts.find(({ type }) => type === 'month')?.value
  const day = parts.find(({ type }) => type === 'day')?.value
  if (!year || !month || !day) throw new RangeError('Could not format a date in the hotel timezone.')
  return `${year}-${month}-${day}`
}

export function hotelDateToUtc(date: string): Date {
  return new Date(`${date}T00:00:00Z`)
}

export function addHotelDays(date: string, days: number): string {
  const value = hotelDateToUtc(date)
  value.setUTCDate(value.getUTCDate() + days)
  return toHotelDate(value)
}

export function isHotelDate(value: string | null): value is string {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const date = hotelDateToUtc(value)
  return !Number.isNaN(date.getTime()) && toHotelDate(date) === value
}
