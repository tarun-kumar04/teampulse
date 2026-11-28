import { Component, h, Prop } from '@stencil/core';

export interface LeaderboardEntry {
  id: string;
  name: string;
  score: number;
  rank?: number;
  detail?: string;
  badge?: string;
}

@Component({ tag: 'tp-leaderboard', styleUrl: 'tp-leaderboard.css', shadow: true })
export class TpLeaderboard {
  @Prop() rows: LeaderboardEntry[] = [];
  @Prop() heading = 'Leaderboard';
  @Prop() scoreLabel = 'Points';
  @Prop() emptyMessage = 'No leaderboard entries yet.';
  @Prop() showRank = true;

  render() {
    return (
      <section aria-label={this.heading}>
        <h3>{this.heading}</h3>
        {this.rows.length ? (
          <div class="scroll"><table>
            <thead><tr>{this.showRank && <th scope="col">Rank</th>}<th scope="col">Participant</th><th scope="col" class="right">{this.scoreLabel}</th></tr></thead>
            <tbody>{this.rows.map((row, index) => (
              <tr>
                {this.showRank && <td><span class="rank">{row.rank ?? index + 1}</span></td>}
                <td><strong>{row.name}</strong>{row.detail && <small>{row.detail}</small>}</td>
                <td class="right"><strong>{row.score}</strong>{row.badge && <small>{row.badge}</small>}</td>
              </tr>
            ))}</tbody>
          </table></div>
        ) : <p class="empty">{this.emptyMessage}</p>}
      </section>
    );
  }
}