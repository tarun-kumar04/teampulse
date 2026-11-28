import { Component, h, Prop, Event, EventEmitter } from '@stencil/core';

export interface DateRange { from: string; to: string; }

@Component({ tag: 'tp-date-range-filter', styleUrl: 'tp-date-range-filter.css', shadow: true })
export class TpDateRangeFilter {
  @Prop({ mutable: true }) from = '';
  @Prop({ mutable: true }) to = '';
  @Prop() max = '';
  @Prop() label = 'Date range';
  @Prop() fromLabel = 'From';
  @Prop() toLabel = 'To';
  @Event({ eventName: 'dateRangeChange', bubbles: true, composed: true }) dateRangeChange: EventEmitter<DateRange>;

  private emitChange = () => this.dateRangeChange.emit({ from: this.from, to: this.to });
  private onFromChange = (event: Event) => {
    this.from = (event.target as HTMLInputElement).value;
    this.emitChange();
  };
  private onToChange = (event: Event) => {
    this.to = (event.target as HTMLInputElement).value;
    this.emitChange();
  };

  render() {
    return <fieldset>
      <legend>{this.label}</legend>
      <label><span>{this.fromLabel}</span><input type="date" value={this.from} max={this.to || this.max || undefined} onInput={this.onFromChange}/></label>
      <label><span>{this.toLabel}</span><input type="date" value={this.to} min={this.from || undefined} max={this.max || undefined} onInput={this.onToChange}/></label>
    </fieldset>;
  }
}