interface HereLineString {
  pushLatLngAlt(lat: number, lng: number, altitude: number): void
  getPointCount(): number
}

interface HereMapObject {}

interface HereGroup extends HereMapObject {
  addObject(object: HereMapObject): void
  getBoundingBox(): object | null
}

interface HereMap {
  addObject(object: HereMapObject): void
  addEventListener(type: string, listener: () => void): void
  getViewModel(): { setLookAtData(data: object): void }
  getViewPort(): { resize(): void }
  dispose(): void
}

interface HereLayers {
  vector: { normal: { map: object } }
}

export interface HereApi {
  service: {
    Platform: new (options: { apikey: string }) => {
      createDefaultLayers(): HereLayers
    }
  }
  Map: new (element: HTMLElement, layer: object, options: object) => HereMap
  geo: {
    LineString: {
      new (): HereLineString
      fromFlexiblePolyline(polyline: string): HereLineString
    }
  }
  map: {
    Group: new () => HereGroup
    Polyline: new (geometry: HereLineString, options: object) => HereMapObject
    Marker: new (position: { lat: number; lng: number }) => HereMapObject
  }
  mapevents: {
    MapEvents: new (map: HereMap) => object
    Behavior: new (events: object) => object
  }
  ui: {
    UI: { createDefault(map: HereMap, layers: HereLayers): object }
  }
}

declare global {
  interface Window {
    H?: HereApi
  }
}

let loading: Promise<HereApi> | undefined
let stylesheet: Promise<void> | undefined
const scripts = new Map<string, Promise<void>>()

function loadStylesheet(): Promise<void> {
  if (!stylesheet) {
    stylesheet = new Promise<void>((resolve, reject) => {
      const link = document.createElement('link')
      link.rel = 'stylesheet'
      link.href = 'https://js.api.here.com/v3/3.2/mapsjs-ui.css'
      link.onload = () => resolve()
      link.onerror = () => {
        link.remove()
        stylesheet = undefined
        reject(new Error('Impossible de charger les styles HERE.'))
      }
      document.head.appendChild(link)
    })
  }
  return stylesheet
}

function loadScript(name: string): Promise<void> {
  const existing = scripts.get(name)
  if (existing) return existing
  const promise = new Promise<void>((resolve, reject) => {
    const script = document.createElement('script')
    script.src = `https://js.api.here.com/v3/3.2/mapsjs-${name}.js`
    script.onload = () => resolve()
    script.onerror = () => {
      script.remove()
      scripts.delete(name)
      reject(new Error(`Impossible de charger le module HERE ${name}.`))
    }
    document.head.appendChild(script)
  })
  scripts.set(name, promise)
  return promise
}

export function loadHereMaps(): Promise<HereApi> {
  if (!loading) {
    loading = (async () => {
      await loadScript('core')
      await loadScript('service')
      await loadScript('ui')
      await loadScript('mapevents')
      await loadStylesheet()
      if (!window.H) throw new Error('Le SDK HERE est indisponible.')
      return window.H
    })().catch((error: unknown) => {
      loading = undefined
      throw error
    })
  }
  return loading
}
