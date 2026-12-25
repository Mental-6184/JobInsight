import * as echartsCore from 'echarts/core'
import {
  BarChart,
  LineChart,
  PieChart,
  MapChart,
  EffectScatterChart
} from 'echarts/charts'
import {
  GridComponent,
  TooltipComponent,
  LegendComponent,
  VisualMapComponent,
  GeoComponent,
  TitleComponent
} from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'

echartsCore.use([
  BarChart,
  LineChart,
  PieChart,
  MapChart,
  EffectScatterChart,
  GridComponent,
  TooltipComponent,
  LegendComponent,
  VisualMapComponent,
  GeoComponent,
  TitleComponent,
  CanvasRenderer
])

export type ECharts = echartsCore.ECharts
export type EChartsOption = echartsCore.EChartsCoreOption
export const { init, registerMap, getMap, getInstanceByDom, graphic } = echartsCore
export default echartsCore
