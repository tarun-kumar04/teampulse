import { Component, h, Prop, Event, EventEmitter } from '@stencil/core';

export type ChallengeStatus = 'ALL' | 'ACTIVE' | 'UPCOMING' | 'ENDED' | 'ARCHIVED';

@Component({ tag: 'tp-challenge-status-filter', styleUrl: 'tp-challenge-status-filter.css', shadow: true })
export class TpChallengeStatusFilter {
  @Prop({ mutable: true }) value: ChallengeStatus = 'ALL';
  @Prop() statuses: ChallengeStatus[] = ['ALL', 'ACTIVE', 'UPCOMING', 'ENDED'];
  @Prop() label = 'Challenge status';
  @Event({ eventName: 'challengeStatusChange', bubbles: true, composed: true }) challengeStatusChange: EventEmitter<ChallengeStatus>;

  private labels: Record<ChallengeStatus, string> = {
    ALL: 'All statuses', ACTIVE: 'Active', UPCOMING: 'Upcoming', ENDED: 'Ended', ARCHIVED: 'Archived'
  };

  private onChange = (event: Event) => {
    this.value = (event.target as HTMLSelectElement).value as ChallengeStatus;
    this.challengeStatusChange.emit(this.value);
  };

  render() {
    return (
        <label>
          <span>{this.label}</span>
          <select onChange={this.onChange}>
            {this.statuses.map(status => (
                <option
                    value={status}
                    selected={this.value === status}
                >
                  {this.labels[status]}
                </option>
            ))}
          </select>
        </label>
    );
  }
}