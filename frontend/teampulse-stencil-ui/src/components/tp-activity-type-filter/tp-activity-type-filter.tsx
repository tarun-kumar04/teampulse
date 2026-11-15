import { Component, h, Prop, Event, EventEmitter } from '@stencil/core';

export interface ActivityOption { label: string; value: string; }

@Component({ tag: 'tp-activity-type-filter', styleUrl: 'tp-activity-type-filter.css', shadow: true })
export class TpActivityTypeFilter {
  @Prop() options: ActivityOption[] = [];
  @Prop({ mutable: true }) value = '';
  @Prop() label = 'Activity type';
  @Prop() allLabel = 'All activity types';
  @Event({ eventName: 'activityTypeChange', bubbles: true, composed: true }) activityTypeChange: EventEmitter<string>;

  private onChange = (event: Event) => {
    this.value = (event.target as HTMLSelectElement).value;
    this.activityTypeChange.emit(this.value);
  };

  render() {
    return (
        <label>
          <span>{this.label}</span>
          <select onChange={this.onChange}>
            <option value="" selected={this.value === ''}>
              {this.allLabel}
            </option>
              {this.options.map(option => (
                  <option
                      value={option.value}
                      selected={this.value === option.value}
                  >
                      {option.label}
                  </option>
              ))}
          </select>
        </label>
    );
  }
}