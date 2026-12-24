export interface Canteen {
  id: number
  name: string
}

export interface Stall {
  id: number
  canteenId: number
  canteenName: string
  floorNumber: number
  name: string
  acceptingOrders: boolean
  waitingDiners: number
}

export type SaleStatus = 'AVAILABLE' | 'SOLD_OUT' | 'OFF_SHELF'

export interface Dish {
  id: number
  name: string
  price: number
  saleStatus: SaleStatus
  photoId: string | null
  stock: number | null
}

const samplePhotos = import.meta.glob<string>('./assets/dishes/*.jpg', { eager: true, import: 'default' })

export function dishPhoto(dish: Pick<Dish, 'name' | 'photoId'>) {
  return dish.photoId ? '/api/catalog/photos/' + dish.photoId : samplePhotos[`./assets/dishes/${dish.name}.jpg`]
}

export interface Menu {
  stall: Stall
  dishes: Dish[]
}

export const saleLabel: Record<SaleStatus, string> = {
  AVAILABLE: '可售',
  SOLD_OUT: '售罄',
  OFF_SHELF: '已下架',
}

const currency = new Intl.NumberFormat('zh-CN', { style: 'currency', currency: 'CNY' })

export function formatPrice(value: number) {
  return currency.format(value)
}

const dishEmojiRules: [RegExp, string][] = [
  [/鸡腿|鸡排|炸鸡/, '🍗'],
  [/面|粉/, '🍜'],
  [/汤|粥/, '🥣'],
  [/番茄|西红柿/, '🍅'],
  [/饭/, '🍚'],
  [/菜|蔬/, '🥬'],
]

export function dishEmoji(name: string) {
  for (const [pattern, emoji] of dishEmojiRules) {
    if (pattern.test(name)) return emoji
  }
  return '🍱'
}

export function dishTone(id: number) {
  return ((id - 1) % 5) + 1
}
