import { Component, h, Prop } from '@stencil/core';

@Component({ tag: 'tp-progress-card', styleUrl: 'tp-progress-card.css', shadow: true })
export class TpProgressCard {
  @Prop() heading: string;
  @Prop() description?: string;
  @Prop() value = 0;
  @Prop() max = 100;
  @Prop() unit = '';
  @Prop() tone: 'mint' | 'peach' | 'lavender' = 'mint';

  render() {
    return (
      <article class={`card tone-${this.tone}`}>
        <div class="copy">
          <h3>{this.heading}</h3>
          {this.description && <p>{this.description}</p>}
          <strong>{this.value}{this.unit ? ` ${this.unit}` : ''}</strong>
          <small>of {this.max}{this.unit ? ` ${this.unit}` : ''}</small>
        </div>
        <tp-progress-ring value={this.value} max={this.max} label="Complete"></tp-progress-ring>
      </article>
    );
  }
}