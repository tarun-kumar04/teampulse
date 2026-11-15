import { Component, h, Prop } from '@stencil/core';

export interface TrendPoint {
  label: string;
  value: number;
  date?: string;
}

@Component({ tag: 'tp-trend-chart', styleUrl: 'tp-trend-chart.css', shadow: true })
export class TpTrendChart {
  @Prop() data: TrendPoint[] = [];
  @Prop() heading ='Trend';
  @Prop() valueLabel = 'Completions';
  @Prop() emptyMessage = 'No trend data available.';
  @Prop() height = 160;
  @Prop() maxValue?: number;

  render() {
    const ceiling = Math.max(1, this.maxValue ?? Math.max(0, ...this.data.map(point => point.value)));
    return (
      <section aria-label={this.heading}>
        <h3>{this.heading}</h3>
        {this.data.length ? (
          <div class="plot" style={{ height: `${this.height}px` }} role="img" aria-label={`${this.valueLabel} trend`}>
            {this.data.map((point, index) => (
              <div class="column" title={`${point.label}: ${point.value} ${this.valueLabel.toLowerCase()}`} key={`${point.date ?? point.label}-${index}`}>
                <strong>{point.value}</strong>
                <span class="bar" style={{ height: `${Math.max(2, point.value / ceiling * 100)}%` }}></span>
                <small>{point.label}</small>
              </div>
            ))}
          </div>
        ) : <p class="empty">{this.emptyMessage}</p>}
      </section>
    );
  }
}