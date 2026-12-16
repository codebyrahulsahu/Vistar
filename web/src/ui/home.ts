import { Catalog, Epg } from '../catalog'
import { clear, h, icon } from '../dom'
import { focused, focusFirst, setFocus } from '../nav/focus'
import { Platform } from '../platform'
import { Store } from '../store'
import { GENRES, type Channel } from '../types'
import { App, makeHeader, type Screen } from './app'
import { artBg, card, fmtTime, langName, liveBadge, logoBox, progressBar } from './widgets'
import { Free } from '../free'
import { buildRows } from '../homerows'

/** Home: a hero for what you watched last, then rows (recent, favourites, categories). Port of HomeActivity. */
const RECENT = -1, FAVS = -2 // stable row keys for the focus-restore below; category rows use their genre id instead

export function homeScreen(p?: { focusId?: string | number; focusRow?: number }, page: 'home' | 'hd' = 'home'): Screen {
  const header = makeHeader(page)
  const shelfLimit = new Map<number, number>()
  const pageTitle = 'HD Channels'
  const jio = Store.loggedIn
  let heroCh: Channel | null = null
  let sig = ''

  const backdrop = h('div', { class: 'homebg' })
  const shade1 = h('div', { class: 'homebg', style: { background: 'linear-gradient(90deg,rgba(7,8,10,.94),rgba(7,8,10,.7),rgba(7,8,10,0))' } })
  const shade2 = h('div', { class: 'homebg', style: { background: 'linear-gradient(180deg,rgba(7,8,10,.55),rgba(7,8,10,0) 25%,rgba(7,8,10,0) 60%,#07080a)' } })
  const hero = h('div', { class: 'hero' })
  const rows = h('div', Platform.isWindows ? { style: { width: '1920px', marginTop: '40px' } } : { style: { position: 'absolute', left: '0', top: '790px', width: '1920px' } })
  // TV: hero/rows are absolutely positioned, so .hcol's own CSS padding-top (218px, for the desktop flow layout
  // below) would just add unwanted empty space above them -- cancel it inline. Desktop needs that padding (it's
  // what pushes the hero down in normal flow), so leave the inline style unset and let the CSS rule apply.
  const categories = page === 'hd' ? h('nav', { class: 'hd-category-picker', 'aria-label': 'HD channel categories' }) : null
  const col = h('div', Platform.isWindows ? { class: 'hcol' } : { class: 'hcol', style: { paddingTop: '0' } }, hero, categories, rows)
  const scroll = h('div', { class: 'hscroll' }, col)
  const loading = h('div', { class: 'empty', style: { left: '96px', top: '260px', fontSize: '28px' } }, page === 'home' ? 'Loading your channels…' : `Loading ${pageTitle}…`)
  let zoom = Math.min(1.25, Math.max(0.55, Number(Store.str('homeDesktopZoom')) || 1))
  const zoomLabel = h('output', { 'aria-live': 'polite' }, `${Math.round(zoom * 100)}%`)
  function setZoom(value: number) {
    zoom = Math.min(1.25, Math.max(0.55, Math.round(value * 100) / 100))
    const host = document.getElementById('app')!
    host.style.setProperty('--home-scale', String(zoom))
    zoomLabel.textContent = `${Math.round(zoom * 100)}%`
    Store.put('homeDesktopZoom', String(zoom))
  }
  const sizes = page === 'home' && Platform.isWindows ? h('div', { class: 'home-size-tools', role: 'group', 'aria-label': 'Home zoom' },
    h('button', { type: 'button', class: 'home-youtube', f: true, onclick: () => setZoom(zoom - 0.15) }, 'Zoom −'),
    zoomLabel,
    h('button', { type: 'button', class: 'home-youtube', f: true, onclick: () => setZoom(zoom + 0.15) }, 'Zoom +'),
    h('button', { type: 'button', class: 'home-youtube', f: true, onclick: () => setZoom(1) }, 'Reset')) : null
  const el = h('div', { class: Platform.isWindows ? 'screen desktop-home desktop-home-scalable' : 'screen' }, backdrop, shade1, shade2, scroll, loading, header.el, sizes, page !== 'home' && h('h1', { class: 'browse-title' }, pageTitle))

  const frac = (s: number, e: number) => Math.max(0, Math.min(1, (Date.now() - s) / Math.max(1, e - s)))
  const homePool = (): Channel[] => { const p = Catalog.playableChannels(); return p.length ? p : Catalog.scanning ? [] : Catalog.freeChannels() }
  const groups = new Map<number, Channel[]>()
  const browsePool = () => Catalog.playableChannels().concat(Catalog.freeChannels()).filter(c => c.hd)
  const play = (c: Channel, rowKey?: number) => App.go('player', { id: c.id,
    list: page === 'hd' ? 'hd' : 'jio',
    chs: page === 'home' ? undefined : groups.get(rowKey ?? -1) || browsePool(),
    from: { name: page, params: { focusId: c.id, focusRow: rowKey } } })

  function bindHero(ch: Channel) {
    heroCh = ch
    backdrop.style.background = artBg(ch.id)
    clear(hero)
    const title = h('div', { class: 'big' }, Catalog.label(ch)), sub = h('div', { class: 'hs' }, langName(ch.lang) + (ch.hd ? ' · HD' : ''))
    const until = h('div', { class: 'until' }, liveBadge(), h('span', null, 'Live now')), desc = h('div', { class: 'hd' }), time = h('div', { class: 'ht hide' })
    const favIc = h('span')
    const paintFav = () => { clear(favIc); favIc.appendChild(icon(Catalog.isFav(ch.id) ? 'star' : 'starO', 28, Catalog.isFav(ch.id) ? 'var(--accent)' : undefined)) }
    paintFav()
    const watch = h('div', { class: 'btn', f: true, 'data-watch': true, onclick: () => play(ch) }, icon('play', 24), 'Watch Live')
    const guide = h('div', { class: 'btn', f: true, onclick: () => App.go('guide') }, icon('guide', 24), 'Guide')
    const fav = h('div', { class: 'btn round', f: true, onclick: () => { Catalog.toggleFav(ch.id); paintFav(); sig = ''; render() } }, favIc)
    hero.appendChild(h('div', { class: 'who' }, logoBox(ch, 56), h('span', null, Catalog.label(ch)), h('span', { class: 'nmb' }, Catalog.numberOf(ch))))
    hero.appendChild(title); hero.appendChild(sub); hero.appendChild(until); hero.appendChild(desc); hero.appendChild(time)
    hero.appendChild(h('div', { class: 'hb' }, watch, jio ? guide : null, fav))
    if (ch.url && !Catalog.twinOf(ch.id)) desc.textContent = 'Free channel: it has no programme guide.'
    Epg.load(ch.id).then((l) => {
      if (heroCh !== ch) return
      const p = Epg.now(l); if (!p) return
      title.textContent = p.title
      const nx = Epg.next(l); sub.textContent = nx ? 'Up next: ' + nx.title + ' at ' + fmtTime(nx.start) : langName(ch.lang) + (ch.hd ? ' · HD' : '')
      const left = Math.max(0, Math.round((p.end - Date.now()) / 60000))
      until.lastChild!.textContent = 'Until ' + fmtTime(p.end) + '  ·  ' + left + ' min left'
      desc.textContent = p.desc
      clear(time); time.className = 'ht'; time.appendChild(h('span', null, fmtTime(p.start))); time.appendChild(progressBar(frac(p.start, p.end))); time.appendChild(h('span', null, fmtTime(p.end)))
    })
  }

  function strip(title: string, list: Channel[], tall: boolean, rowKey: number): HTMLElement | null {
    if (!list.length) return null
    const st = h('div', { class: 'strip' })
    const limit = page === 'home' ? list.length : shelfLimit.get(rowKey) || 24
    list.slice(0, limit).forEach((c) => {
      const sub = (c.url ? Free.catName(c.lang) : langName(c.lang)) + (Platform.isWindows && c.hd ? ' · HD' : '')
      const open = () => play(c, rowKey)
      const fav = () => { Catalog.toggleFav(c.id); sig = ''; render() }
      const cd = Platform.isWindows && rowKey !== RECENT
        ? h('div', { class: 'home-channel card', f: true, 'data-id': c.id, onclick: open, onvhold: fav },
          h('div', { class: 'home-channel-art' }, logoBox(c, 128), Catalog.isFav(c.id) && h('span', { class: 'star' }, icon('star', 24))),
          h('div', { class: 'home-channel-title', title: Catalog.label(c) }, Catalog.label(c)),
          h('div', { class: 'home-channel-meta' }, sub))
        : card(c, sub, open, fav, tall)
      cd.addEventListener('vfocus', () => reveal(cd, st))
      st.appendChild(cd)
    })
    if (list.length > limit) st.appendChild(h('button', { class: 'btn home-more', type: 'button', f: true, onclick: () => {
      shelfLimit.set(rowKey, limit + 24); sig = ''; render()
      const next = rows.querySelectorAll<HTMLElement>(`[data-row="${rowKey}"] .home-channel`)[limit]
      if (next) setFocus(next)
    } }, 'Show more'))
    return h('div', { class: 'sec', 'data-row': rowKey }, h('h2', null, title), st)
  }

  /** Keep the focused card on screen: scroll the strip sideways and the page up/down. */
  function reveal(cd: HTMLElement, st: HTMLElement) {
    if (Platform.isWindows) { cd.scrollIntoView({ block: 'nearest', inline: 'nearest' }); return } // native scroll (mouse wheel/scrollbar) handles the rest
    const x = cd.offsetLeft
    st.style.transition = 'transform .2s'; st.style.transform = `translateX(${-Math.max(0, x - 96 - 400)}px)`
    const sec = st.parentElement as HTMLElement
    const y = sec.offsetTop + 790
    col.style.transform = `translateY(${-Math.max(0, y - 150)}px)`
    setHeader(true)
  }
  function setHeader(scrolled: boolean) { header.el.style.opacity = scrolled ? '0' : '1'; header.el.style.pointerEvents = scrolled ? 'none' : '' }
  function scrollTop() { if (Platform.isWindows) window.scrollTo(0, 0); else col.style.transform = 'translateY(0)' }

  function render() {
    header.update()
    const pool = page === 'home' ? homePool() : browsePool()
    loading.style.display = pool.length ? 'none' : ''
    if (!pool.length && page !== 'home') loading.textContent = Free.loading || Catalog.scanning ? `Loading ${pageTitle}…` : `No ${pageTitle} channels available.`
    hero.style.display = pool.length ? '' : 'none'
    if (!pool.length) { clear(rows); if (categories) clear(categories); sig = ''; return }
    const cats = buildRows(Catalog.playableChannels(), Catalog.freeChannels(), Store.genres, Store.langs, (c) => Free.catName(c.lang))
    const target = page !== 'home' ? Catalog.recents().find(c => pool.some(x => x.id === c.id)) || pool[0] : Catalog.recents()[0] || Catalog.favourites()[0] || (cats[0] && cats[0].list[0]) || pool[0]
    if (!heroCh || heroCh.id !== target.id) bindHero(target)
    const specs: Array<[string, Channel[], boolean, number]> = [
      ['Recently watched', Catalog.recents(), false, RECENT],
      ['Your favourites', Catalog.favourites(), true, FAVS],
    ]
    if (page === 'home') cats.forEach(r => specs.push([r.name + '  ·  ' + r.list.length + ' channels', r.list.slice(0, 14), true, r.genre]))
    else {
      specs.length = 0
      groups.clear()
      const byCategory = new Map<string, Channel[]>()
      for (const c of pool) {
        const label = c.url ? Free.catName(c.lang) : GENRES.find(([id]) => id === c.cat)?.[1] || 'Other'
        const shelf = byCategory.get(label) || []
        shelf.push(c); byCategory.set(label, shelf)
      }
      Array.from(byCategory).sort(([a], [b]) => a.localeCompare(b)).forEach(([label, list], key) => {
        groups.set(key, list)
        if (p?.focusRow === key && !shelfLimit.has(key)) {
          const index = list.findIndex(c => c.id === p.focusId)
          if (index >= 24) shelfLimit.set(key, (Math.floor(index / 24) + 1) * 24)
        }
        specs.push([`${label}  ·  ${list.length} channels`, list, true, key])
      })
    }
    const next = specs.map((s) => s[0] + ':' + s[1].map((c) => c.id + (Catalog.isFav(c.id) ? '*' : '')).join(',')).join('|')
    if (next === sig) return
    sig = next
    if (categories) {
      clear(categories)
      specs.forEach(([label, list, , key]) => {
        const name = label.slice(0, label.lastIndexOf('  ·  '))
        categories.appendChild(h('button', { class: 'hd-category', type: 'button', f: true,
          'aria-label': `${name}, ${list.length} channels`, onclick: () => {
            const shelf = rows.querySelector<HTMLElement>(`[data-row="${key}"]`)
            shelf?.scrollIntoView({ block: 'start' })
            const first = shelf?.querySelector<HTMLElement>('.card')
            if (first) setFocus(first)
          } }, h('span', { class: 'hd-category-name' }, name), h('span', { class: 'hd-category-count' }, list.length)))
      })
    }
    const keepFocus = focused() && rows.contains(focused())
    clear(rows)
    specs.forEach((s) => { const sct = strip(s[0], s[1], s[2], s[3]); if (sct) rows.appendChild(sct) })
    if (!keepFocus && !focused()) focusFirst('[data-watch]')
  }

  return {
    el,
    mount() {
      if (Platform.isWindows) setZoom(zoom)

      Catalog.onChange = render; Catalog.start(false); render()
      // the channel may also sit in "Recently watched" (it was just played), so look in its own row first or that
      // would always win just by being searched first
      const target = p && p.focusId != null
        ? (rows.querySelector(`[data-row="${p.focusRow}"] [data-id="${p.focusId}"]`) as HTMLElement | null) ||
          (rows.querySelector(`[data-id="${p.focusId}"]`) as HTMLElement | null)
        : null
      if (target) setFocus(target); else focusFirst('[data-watch]')
    },
    unmount() { Catalog.onChange = null },
    onBack() {
      const f = focused()
      if (f && rows.contains(f)) { scrollTop(); setHeader(false); focusFirst('[data-watch]'); return true }
      return false
    },
    onKey(a) {
      // moving up out of the first row returns to the hero and the header
      if (a.type === 'dir' && a.dir === 'up') { const f = focused(); if (f && hero.contains(f)) { setHeader(false); scrollTop() } }
      if (a.type === 'dir' && a.dir === 'up') { const f = focused(); if (f && rows.contains(f)) { const first = rows.querySelector('.card'); if (first && f.parentElement === (first as HTMLElement).parentElement) { scrollTop(); setHeader(false); focusFirst('[data-watch]'); return true } } }
      if (a.type === 'dir' && a.dir === 'down') { const f = focused(); if (f && hero.contains(f)) { const first = rows.querySelector('.card') as HTMLElement | null; if (first) { setFocus(first); return true } } }
      return false
    },
  }
}
