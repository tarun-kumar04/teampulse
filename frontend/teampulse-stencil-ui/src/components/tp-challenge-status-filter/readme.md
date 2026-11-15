# tp-challenge-status-filter



<!-- Auto Generated Below -->


## Properties

| Property   | Attribute | Description | Type                                                       | Default                                  |
| ---------- | --------- | ----------- | ---------------------------------------------------------- | ---------------------------------------- |
| `label`    | `label`   |             | `string`                                                   | `'Challenge status'`                     |
| `statuses` | --        |             | `ChallengeStatus[]`                                        | `['ALL', 'ACTIVE', 'UPCOMING', 'ENDED']` |
| `value`    | `value`   |             | `"ACTIVE" \| "ALL" \| "ARCHIVED" \| "ENDED" \| "UPCOMING"` | `'ALL'`                                  |


## Events

| Event                   | Description | Type                                                                    |
| ----------------------- | ----------- | ----------------------------------------------------------------------- |
| `challengeStatusChange` |             | `CustomEvent<"ACTIVE" \| "ALL" \| "ARCHIVED" \| "ENDED" \| "UPCOMING">` |


----------------------------------------------

*Built with [StencilJS](https://stenciljs.com/)*
