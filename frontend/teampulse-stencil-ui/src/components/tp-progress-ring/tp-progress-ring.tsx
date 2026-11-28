import { Component, h, Prop } from '@stencil/core';

@Component({ tag: 'tp-progress-ring', styleUrl: 'tp-progress-ring.css', shadow: true })
export class TpProgressRing {
  @Prop() value = 0;
  @Prop() max = 100;
  @Prop() size = 112;
  @Prop() stroke = 10;
  @Prop() label = 'Progress';
  @Prop() displayValue = true;

  render() {
    const max = Math.max(1, this.max);
    const percentage = Math.min(100, Math.max(0, (this.value / max) * 100));
    const radius = (this.size - this.stroke) / 2;
    const circumference = 2 * Math.PI * radius;
    const offset = circumference * (1 - percentage / 100);
    return (
      <div class="ring" style={{ width: `${this.size}px`, height: `${this.size}px` }} role="img" aria-label={`${this.label}: ${Math.round(percentage)} percent`}>
        <svg viewBox={`0 0 ${this.size} ${this.size}`} width={this.size} height={this.size} aria-hidden="true">
          <circle class="track" cx={this.size / 2} cy={this.size / 2} r={radius} fill="none" stroke-width={this.stroke}/>
          <circle class="progress" cx={this.size / 2} cy={this.size / 2} r={radius} fill="none" stroke-width={this.stroke} stroke-dasharray={circumference} stroke-dashoffset={offset} stroke-linecap="round"/>
        </svg>
        <span class="center">
          <strong>{this.displayValue ? `${Math.round(percentage)}%` : this.value}</strong>
          <small>{this.label}</small>
        </span>
      </div>
    );
  }
}