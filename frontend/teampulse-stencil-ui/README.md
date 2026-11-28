# TeamPulse UI

A framework-independent TeamPulse component library built with Stencil and TypeScript. It distributes standards-based Web Components and type declarations for use by Svelte, React, Angular, or plain HTML applications.

## Components

- `tp-metric-card`
- `tp-progress-ring`
- `tp-progress-card`
- `tp-leaderboard`
- `tp-trend-chart`
- `tp-activity-type-filter`
- `tp-challenge-status-filter`
- `tp-date-range-filter`

The components currently provide eight entries: the package also exposes the Stencil loader and generated per-component declarations.

## Local development

```sh
cd frontend/teampulse-stencil-ui
npm install
npm run build
npm test
npm pack --dry-run
```

`npm run build` uses `stencil build`; `npm test` runs Stencil's spec tests. `npm run generate` scaffolds a component.

## Integration

Build/register the package through the generated loader:

```typescript
import { defineCustomElements } from "teampulse-ui/loader";

defineCustomElements();
```

The TeamPulse web application consumes this package as `teampulse-ui` after npm dependencies are installed.

Example:

```html
<tp-metric-card
  label="Total Activities"
  value="128"
  note="Activities completed this month"
  trend="12%"
  tone="mint"
></tp-metric-card>
```

Supported metric tones include `mint`, `peach`, `lavender`, and `neutral`.

## Components and events

- `tp-leaderboard` accepts `rows` and must only receive data the consuming application is authorized to display.
- `tp-trend-chart` accepts chart `data`.
- `tp-activity-type-filter` emits `activityTypeChange`.
- `tp-challenge-status-filter` emits `challengeStatusChange`.
- `tp-date-range-filter` emits `dateRangeChange` with `{ from, to }`.

Custom events bubble and are composed across Shadow DOM boundaries.

## Package structure

```text
teampulse-stencil-ui/
├── src/components/       Component sources and specs
├── loader/               Generated custom-element loader
├── dist/                 Generated package output after build
├── package.json
└── stencil.config.ts
```

Generated `dist/` and `loader/` contents should be produced by the build rather than maintained as source-of-truth documentation.

## Privacy

The library is presentation-only. Consumers must apply service-level authorization and never pass individual employee wellness records to Manager-only views unless an approved privacy policy explicitly permits it.
