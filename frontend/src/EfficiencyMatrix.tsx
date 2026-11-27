import { useState } from 'react'
import type { EnergyBranch } from './analyticsApi'
import { energyNumber } from './analyticsFormat'

const trafficMetrics = {
  perVisitor: 'На посетителя',
  perShipment: 'На отправление',
  perKg: 'На кг груза',
} as const
type Metric = keyof typeof trafficMetrics
const quadrantLabels = ['Низкие удельные затраты', 'Проверить загрузку', 'Проверить здание', 'Разобрать в первую очередь']
const quadrantHints = [
  'По обеим осям расход не выше медианы группы. Сравните практики работы с другими объектами.',
  'На единицу работы расход выше медианы. Проверьте загрузку и использование площадей.',
  'На квадратный метр расход выше медианы. Проверьте отопление, освещение и теплопотери.',
  'Оба показателя выше медианы. Проверьте загрузку, показания и эксплуатацию здания.',
]
const quadrantOrder = [1, 3, 0, 2]

function median(values: number[]) {
  const ordered = values.toSorted((a, b) => a - b)
  const middle = Math.floor(ordered.length / 2)
  return ordered.length % 2 ? ordered[middle] : (ordered[middle - 1] + ordered[middle]) / 2
}

export function EfficiencyMatrix({ branches, typeNames, single, onResetBranch }: {
  branches: EnergyBranch[]
  typeNames: Map<string, string>
  single: boolean
  onResetBranch: () => void
}) {
  const [cohortKey, setCohort] = useState('')
  const [metricKey, setMetric] = useState<Metric | null>(null)
  const [selected, setSelected] = useState('')
  const [limit, setLimit] = useState(12)
  const groups = new Map<string, EnergyBranch[]>()
  for (const branch of branches) {
    const key = branch.site.regionCode + ':' + branch.site.typeCode
    const group = groups.get(key) ?? []
    group.push(branch)
    groups.set(key, group)
  }
  const cohorts = [...groups.entries()].sort((a, b) => {
    const count = (items: EnergyBranch[]) => items.filter(branch => branch.perArea !== null).length
    return count(b[1]) - count(a[1]) || a[0].localeCompare(b[0])
  })
  const [activeKey, cohort] = cohorts.find(([key]) => key === cohortKey) ?? cohorts[0] ?? ['', []]
  const sample = cohort[0]?.site
  const metrics = (Object.keys(trafficMetrics) as Metric[]).filter(key =>
    cohort.filter(branch => branch.perArea !== null && branch[key] !== null).length >= 2)
  const preferred = sample?.typeCode === 'OFFICE' ? 'perVisitor' : 'perKg'
  const metric = metricKey && metrics.includes(metricKey) ? metricKey : metrics.includes(preferred) ? preferred : metrics[0]
  const eligible = cohort.flatMap(branch => {
    const x = branch.perArea
    const y = metric ? branch[metric] : null
    return x !== null && y !== null ? [{ branch, x, y }] : []
  })
  const hasMatrix = eligible.length >= 2
  const xMedian = hasMatrix ? median(eligible.map(point => point.x)) : 0
  const yMedian = hasMatrix ? median(eligible.map(point => point.y)) : 0
  const maxX = Math.max(1e-8, ...eligible.map(point => point.x)) * 1.15
  const maxY = Math.max(1e-8, ...eligible.map(point => point.y)) * 1.15
  const maxEnergy = Math.max(1, ...eligible.map(point => point.branch.energyKwh ?? 0))
  const points = eligible.map(point => ({
    ...point,
    quadrant: (point.x > xMedian ? 2 : 0) + (point.y > yMedian ? 1 : 0),
  }))
  const detail = points.find(point => point.branch.site.code === selected)
  const xPercent = (x: number) => 5 + x / maxX * 90
  const yPercent = (y: number) => 95 - y / maxY * 90

  function selectGroup(key: string) {
    setCohort(key)
    setMetric(null)
    setSelected('')
    setLimit(12)
  }

  return <section className="panel matrix" id="analytics-matrix" tabIndex={-1} aria-labelledby="matrix-title">
    <div className="panel-heading">
      <h2 id="matrix-title">Матрица энергоэффективности</h2>
      <p>Сравнение объектов одного типа в одном регионе за выбранный месяц.</p>
    </div>
    <div className="inset matrix-body">
      {single ? <div className="matrix-empty">
        <p>Для сравнения нужны хотя бы два отделения.</p>
        <button type="button" className="button quiet" onClick={onResetBranch}>Снять фильтр по отделению</button>
      </div> : <>
        {cohorts.length > 0 && <div className="matrix-filters">
          <label>Группа сравнения<select value={activeKey} onChange={event => selectGroup(event.target.value)}>
            {cohorts.map(([key, items]) => <option key={key} value={key}>
              {items[0].site.regionName} · {typeNames.get(items[0].site.typeCode) ?? items[0].site.typeCode}
            </option>)}
          </select></label>
          {metric && <label>Показатель нагрузки<select value={metric} onChange={event => {
            setMetric(event.target.value as Metric)
            setSelected('')
            setLimit(12)
          }}>
            {metrics.map(key => <option key={key} value={key}>{trafficMetrics[key]}</option>)}
          </select></label>}
        </div>}
        {hasMatrix ? <>
          <p className="muted">По площади и загрузке сравниваются {points.length} из {cohort.length} объектов группы.
            Размер точки соответствует расходу энергии. Выберите точку или строку, чтобы открыть детали.</p>
          <div className="matrix-chart" role="group" aria-label="Диаграмма сравнения отделений">
            <span className="matrix-y">кВт·ч {trafficMetrics[metric].toLowerCase()}</span>
            <div className="matrix-plot">
              <div className="matrix-median-x" style={{ left: xPercent(xMedian) + '%' }} aria-hidden="true" />
              <div className="matrix-median-y" style={{ top: yPercent(yMedian) + '%' }} aria-hidden="true" />
              {points.map(point => <button type="button" key={point.branch.site.code} className={'matrix-dot quadrant-' + point.quadrant}
                title={point.branch.site.name}
                aria-label={point.branch.site.code + ' · ' + point.branch.site.name}
                aria-pressed={selected === point.branch.site.code}
                style={{ left: xPercent(point.x) + '%', top: yPercent(point.y) + '%',
                  '--dot-size': (18 + 24 * Math.sqrt((point.branch.energyKwh ?? 0) / maxEnergy)) + 'px' } as React.CSSProperties}
                onClick={() => setSelected(point.branch.site.code)} />)}
            </div>
            <span className="matrix-x">кВт·ч на м²</span>
          </div>
          <p className="matrix-medians">Медианы группы <strong>{energyNumber(xMedian)} кВт·ч/м²</strong> и <strong>{energyNumber(yMedian)} кВт·ч {trafficMetrics[metric].toLowerCase()}</strong>.</p>
          <ul className="matrix-legend" aria-label="Зоны сравнения">{quadrantOrder.map(index => <li key={index}>
            <span className={'matrix-key quadrant-' + index} aria-hidden="true" />{quadrantLabels[index]}
          </li>)}</ul>
          {detail && <div className="matrix-detail" aria-live="polite">
            <p className="matrix-quadrant"><span className={'matrix-key quadrant-' + detail.quadrant} aria-hidden="true" />{quadrantLabels[detail.quadrant]}</p>
            <h3>{detail.branch.site.name}</h3>
            <p>{detail.branch.site.code} · {energyNumber(detail.branch.energyKwh)} кВт·ч
              · {energyNumber(detail.branch.area)} м² {detail.branch.heatedArea ? 'отапливаемой площади' : 'по карточке'}</p>
            <p><strong>{energyNumber(detail.x)} кВт·ч/м²</strong> и <strong>{energyNumber(detail.y)} кВт·ч {trafficMetrics[metric].toLowerCase()}</strong></p>
            <p>{quadrantHints[detail.quadrant]}</p>
            <a className="back-link" href={'#/branches/' + encodeURIComponent(detail.branch.site.code)}>Открыть карточку отделения</a>
          </div>}
          <table className="matrix-table">
            <caption className="analytics-screenreader">Показатели отделений для сравнения</caption>
            <thead><tr><th scope="col">Объект</th><th scope="col">кВт·ч/м²</th><th scope="col">кВт·ч {trafficMetrics[metric].toLowerCase()}</th></tr></thead>
            <tbody>{points.slice(0, limit).map(point => <tr key={point.branch.site.code}>
              <th scope="row"><button type="button" aria-pressed={selected === point.branch.site.code}
                onClick={() => setSelected(point.branch.site.code)}>
                {point.branch.site.code}<span>{point.branch.site.name}</span>
              </button></th><td>{energyNumber(point.x)}</td><td>{energyNumber(point.y)}</td>
            </tr>)}</tbody>
          </table>
          {points.length > limit && <button type="button" className="button quiet" onClick={() => setLimit(value => value + 12)}>
            Показать ещё объекты
          </button>}
        </> : <p className="muted">Нужны полные показания, площадь и данные о работе хотя бы двух объектов.
          Выберите другую группу или загрузите месячные данные.</p>}
      </>}
    </div>
  </section>
}
