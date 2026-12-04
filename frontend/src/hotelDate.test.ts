import { describe, expect, it } from 'vitest'
import { addHotelDays, hotelDateToUtc, isHotelDate, toHotelDate } from './hotelDate'

describe('hotel timezone dates', () => {
  it('uses the Asia/Manila date across the local midnight boundary', () => {
    expect(toHotelDate(new Date('2026-11-21T15:59:59Z'))).toBe('2026-11-21')
    expect(toHotelDate(new Date('2026-11-21T16:00:00Z'))).toBe('2026-11-22')
  })

  it('keeps calendar arithmetic independent of the browser timezone', () => {
    expect(addHotelDays('2026-12-31', 1)).toBe('2027-01-01')
    expect(addHotelDays('2028-02-28', 1)).toBe('2028-02-29')
    expect(hotelDateToUtc('2026-11-22').toISOString()).toBe('2026-11-22T00:00:00.000Z')
    expect(isHotelDate('2026-11-22')).toBe(true)
    expect(isHotelDate('2026-02-30')).toBe(false)
    expect(isHotelDate(null)).toBe(false)
  })
})
