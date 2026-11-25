export const today = () => new Date().toLocaleDateString('sv-SE')
const formatDate = new Intl.DateTimeFormat('ru-RU', { timeZone: 'UTC' })
export const dateLabel = (date: string) => formatDate.format(new Date(date))
export const numberLabel = (value: string) => value.replace('.', ',')
export const feedback = (error: unknown, fallback: string) => error instanceof Error ? error.message : fallback
