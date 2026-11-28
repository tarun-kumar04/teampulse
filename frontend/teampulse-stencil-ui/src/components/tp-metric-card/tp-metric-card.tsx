import { Component, h, Prop } from '@stencil/core';

@Component({
  tag: 'tp-metric-card',
  styleUrl: 'tp-metric-card.css',
  shadow: true
})
export class TpMetricCard {
  @Prop() label: string;
  @Prop() value: string | number;
  @Prop() note?: string;
  @Prop() trend?: string;
  @Prop() tone: 'mint' | 'peach' | 'lavender' | 'neutral' = 'mint';

  render() {
    return (
      <article class={`card tone-${this.tone}`}>
        <span class="label">{this.label}</span>
        <strong class="value">{this.value}</strong>
        {(this.note || this.trend) && <span class="meta">{this.note}<b>{this.trend}</b></span>}
      </article>
    );
  }
}
