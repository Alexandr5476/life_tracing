# LifeTracing design references

This directory contains visual reference material for the LifeTracing Android UI.

## Authority and purpose

The screenshots in `reference/` are **visual references, not pixel-perfect UI specifications**.

For application behavior, data, state transitions, available actions, and exact product semantics, the authoritative sources are the documents in `docs/spec/`.

Priority when implementing UI:

1. `docs/spec/` — authoritative product/domain behavior.
2. Existing reusable LifeTracing Compose components and established design-system rules.
3. `docs/design/DESIGN.md` — general visual language and initial design tokens.
4. Screenshots in `docs/design/reference/` — examples of composition, density, hierarchy, and approximate screen structure.

A screenshot must never override product semantics from the specifications.

## Reference screenshots are intentionally approximate

The screenshots were generated during design exploration in Google Stitch. They are not a single internally consistent finished design.

Therefore:

- the same component may look slightly different in different screenshots;
- spacing, typography, corner radii, button shapes, colors, or other repeated details may differ accidentally;
- some controls or minor functionality may be missing;
- some visible functionality may be approximate or outdated;
- text content is illustrative;
- not every state or edge case is represented.

Do not reproduce these inconsistencies in the application.

Once a reusable component or token has been established in the codebase, use it consistently across screens instead of restyling it to match each screenshot individually.

Context-specific dimensions may vary when there is a real layout reason, but shared visual properties such as component shape, color semantics, typography role, interaction style, and general spacing rules should remain consistent.

## Design-system interpretation

`DESIGN.md` describes the initial visual direction named **Calibrated Precision**:

- calm, professional, information-dense interface;
- cool-neutral surfaces;
- restrained teal accent;
- typography-led hierarchy;
- compact spacing based on a 4 dp rhythm;
- tonal layers and subtle outlines rather than heavy shadows;
- geometric-soft shapes;
- restrained corner radii;
- compact controls rather than oversized consumer-app UI.

The structured token block at the beginning of `DESIGN.md` is the baseline for the initial Compose theme where exact token values are required.

The prose and screenshots explain visual intent. If an exact numeric value in the prose or a screenshot differs slightly from the structured token block, do not create duplicate tokens merely to match that individual example.

The initial light theme should preserve the overall visual character of the Stitch references. Dark theme is not fully specified by the references and should be a coherent dark counterpart of the same design language rather than an attempt to infer exact nonexistent reference values.

## Reusable components take precedence

As implementation proceeds, the real Compose design system becomes the canonical representation of recurring UI components.

For example, after the project establishes a standard:

- primary button;
- secondary button;
- card;
- section header;
- input field;
- list row;
- chip;
- progress indicator;

future screens should reuse those components.

Do not alter a shared component's radius, stroke, typography, or other design properties solely because one Stitch screenshot shows a slightly different rendition.

If a reference suggests a genuinely useful new variant, introduce it deliberately as a named component/variant rather than creating an ad-hoc one-screen exception.

### Shared Compose entry points

| Change | Shared implementation |
| --- | --- |
| Action shape, padding and interaction states | `ui/components/LifeTracingControls.kt` owns the styles for each role, including `LifeTracingPrimaryButton` and `AddIconButton`. Screens choose the role and position. |
| Selection | `LifeTracingChoiceButton` owns the selected state and the choice indicator. `SelectionMark` also marks menu items and chips. `FilterOption` outlines the active filter without moving nearby options. Keep the localized option label stable as selection changes. |
| List surface, spacing and row layout | `RecordList` and `CompletedContent` in `ui/components/RecordList.kt`. Day and Plan both use `plan/PlanScreen.kt` → `PlanRows`. |
| Primary navigation | Mount a single `PrimaryTabs` beside the currently displayed destination in `MainActivity`, including Day. Each tab keeps its Android accessibility identity when a new destination replaces the content. In compact mode, measure the selected label and reserve at least one touch target per neighbouring icon. If even the available width cannot hold the word, use a shaped selection indicator with the full spoken label. The same input boundary covers the tabs and the screen while the timer explanation is open. |
| Titles and actions | `ui/components/Headings.kt` owns screen, item and section headings. `AdaptiveActionRow` keeps full-size actions beside whole words when they fit and wraps controls below the label when space is limited. Catalog rows reserve reading width for long names and keep the launch icons together. |
| Field editors | `editor/SharedFieldEditor.kt` groups fields in templates and steps. Each group has an ordinal and a type, with the name in the input. Keep the full name, ordinal and step path in accessibility labels. The owner of each draft controls identities, inheritance and available types. `editor/CategoryOptions.kt` owns the category actions and the checkbox preset, including independent clearing and the guard against stale selections. |
| Step order | `editor/SequenceManipulationAccessibility.kt` pairs compact positions with complete spoken descriptions in the selection and destination list. Keep controls and steps together. Preserve validation feedback, focus and the distinction between retrying a read and saving. |
| Previous and next dates | The Day header, calendar, Plan and statistics use `PeriodButton` in `ui/components/Disclosure.kt`. Use `PeriodTitleButton` for selectable dates in Day and Plan. It gives the displayed range the full width between the arrows. Use `periodHeading` to announce the new period while the arrows retain focus. The statistics results announce the selected range themselves. Keep Plan creation beside week navigation, outside the scrolling records. `CalendarText` measures the available width before abbreviating a month. `TemporalValue` uses the same display and reading for an editable date and a read-only boundary. Period navigation and disclosure use the same direction-aware vector. Give the action a localized name and keep decorative glyphs out of accessibility text. |
| Spoken labels | A clickable parent can identify a whole record or supply the name and state. Use `RecordReading` in `RecordList.kt` to keep the remaining facts audible once. `Modifier.describedByParent()` leaves the visible label in place when an accessible parent already gives its full reading. Check both a filled and an empty input with TalkBack. A single text node with a separate accessible name can be read once, while duplicate labels on parent and child may both be spoken. |
| Active sequence | `SequenceHeading` places progress by the title. `SequenceStatus` and `CurrentStep` show the state and main reading. Place `StepControls` before `SequenceTimes` so wrapped secondary times do not push commands below the first screen. |
| Display of elapsed time | `ui/DurationLabel.kt` formats both visible and spoken durations from the same units. Spoken forms use localized plurals. The active card, expanded view and notification derive their primary reading from the domain's `LiveClock.kt`. Android drives the running notification chronometer. |
| Clock ranges, dates and zones | `ui/HistoricalRange.kt` distinguishes compact clocks from details and comparisons. `history/RecordTiming.kt` lays out the same endpoints for viewing and editing. Its `recordMetrics` gives the Activity, Sequence and performed step the same duration block, with extra pause and wall time only when relevant. Use `DurationMetric` for a labeled value that needs full spoken units. `ui/components/TemporalInput.kt` preserves the original instant until the user changes it. |
| Library and launcher | `ui/components/Catalog.kt` renders sections and rows. Its `catalogNeedsKeyboardSpace` gives the first search result priority in a short window above the software keyboard. The Library tab bar returns when the keyboard closes. Creation actions scroll after the results in the launcher. `CatalogLabels.kt` disambiguates namesakes by type and place. When the parent already names a label, avoid a second reading from its printed text. `CatalogPolicy.kt` handles membership and pin order. The domain's `LibraryLaunchPolicy.kt` determines available actions. |
| Confirmations and editors | `ui/components/RecordDialog.kt` groups the object, consequences and actions. `editor/TemplateEditorFrame.kt` keeps the editor title, save controls and errors accessible. |

For visual checks, compare the same record and state at the same width. Repeat with long translations, system font scaling, keyboard focus and both themes. Check the actual tap bounds of neighbouring controls, the reading order and the rendered text.

## Specific reference notes

`activity-editor-full.png` and `activity-editor-collapsible.png` are two exploratory views of the same conceptual Activity editor.

They should be used to understand:

- collapsible sections;
- grouping;
- information hierarchy;
- possible controls and layouts.

They are not two independent specifications and do not need to agree in every repeated visual detail.

`statistics-running.png` is sufficient as the current Statistics visual reference. A separate Statistics overview reference was intentionally omitted because it did not provide a reliable additional design signal.

## Localization

Reference screenshots may contain English text, but production UI must not derive language behavior from screenshots.

LifeTracing initially supports:

- English;
- Russian.

User-facing production strings must use Android string resources and must not be hardcoded in Compose code.

Layouts should tolerate realistic Russian/English text-length differences instead of being tuned only for screenshot text.

## Scaling

A scrollable record dialog starts with the object heading. The keyboard can focus it without activating a text input. Headings, status and other read-only keyboard destinations share the visible `Modifier.readingFocus()` indication. Prefer a dedicated input as the explicit initial target for a task such as a new name or search.

When saving a preference temporarily disables a focused choice, return keyboard focus to it on publication unless the user has navigated since. Moving to the archive or the continuous measurement switch takes precedence over automatic recovery.

Settings provides two app-level scaling preferences.

| Preference | Minimum | Maximum | Step | Default |
| --- | ---: | ---: | ---: | ---: |
| Interface size | 90% | 120% | 5% | 100% |
| Text size | 90% | 130% | 5% | 100% |

These preferences are additive to Android system display and font scaling; app-level text scale must never neutralize or replace system accessibility font scaling. Layouts must reflow without assuming a fixed text height. Design-reference screenshots represent only the 100% / 100% baseline.

## Motion

LifeTracing motion is minimal, fast, functional, and restrained: no decorative bouncing, gratuitous delays, or slow cinematic transitions. State changes must never wait on decorative animation.

- Micro interaction: 100 ms.
- Normal UI transition: 160 ms.
- Structural expand/collapse: 220 ms; this is normally the upper bound for ordinary UI motion.

Future ordinary transitions should use the `LifeTracingMotion` duration tokens with explicit finite specs (normally tween-based), rather than accidental library default springs. Springs, bounce, and overshoot are not default behavior; introduce a spring only when a specific interaction genuinely benefits from physical motion. Do not disable Android/Compose motion-duration scaling, so standard Compose animation mechanisms can respect users who effectively disable animations.

## Interaction feedback

Keep Material press feedback and ripples enabled. Rounded interactive surfaces must use the same effective shape for their visual surface and interaction clipping. For custom click targets, prefer a shaped Material `Surface`, or clip to the intended shape before adding indication/clickable behavior; never place an unclipped rectangular indication layer over a rounded container.

## Evolution

These references are a starting point, not a permanent constraint on improvement.

The visual language may become more refined as real reusable Compose components are implemented. New screens should primarily follow the established application design system, using these screenshots as contextual inspiration rather than repeatedly reconstructing Stitch output.
