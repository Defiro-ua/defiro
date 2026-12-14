export const workingDayUnit = (days: number | null) => (days === 1 ? 'dia útil' : 'dias úteis')

export const workingDays = (days: number) => `${days} ${workingDayUnit(days)}`
