# LifeTracing implementation clarifications

Read this addendum together with the frozen product v0.16, domain v0.10, and database v0.6 specifications. The December preview product decisions in §§3.6, 14, 16, 31, 33–34, 38–41 and 45 supersede earlier conflicting text.

## Canonical completed-History display

The approved production History Parent narrows product-spec §42 only for canonical completed-History detail. Field and Category-option labels stay frozen in historical executions. Use the snapshot local override when present, otherwise its `name_at_creation` or `label_at_creation`. For these field and option labels, completed History does not consult mutable template metadata, so later source rename/archive/schema evolution cannot reinterpret a stored result. Stable source Field and option identities, Statistics grouping, and all non-History Template, Plan, and SequenceTemplate rename-propagation semantics remain unchanged.

History navigation derives its reachable newest date from the latest persisted completed root's `primaryLocalDate`, or current local date when later. It never treats the current device date as a hard cap, so a later original-zone date remains reachable after a device timezone change or wall-clock rollback. The lookup uses bounded existing-index reads and does not reinterpret persisted timestamps or load unbounded history. Completed-History paging remains the bounded canonical read.

The v10 index-only migration adds bounded exact newest-root access paths: `(context_type, status, deleted_at_ms, primary_local_date)` for standalone nondeleted completed Activity roots and `(status, primary_local_date)` for Sequence roots. The latter uses one lookup per terminal status. These indexes change neither durable History semantics nor stored values.

## Original-zone completed-History presentation

Canonical completed roots project the existing non-null `original_zone_id` and optional
`original_utc_offset_minutes` directly from bounded root discovery rows. Detail roots and
performed Sequence children retain the same stored provenance. No device-zone fallback,
persistence normalization, migration, or additional temporal lookup is permitted.

Compact ranges contain local clocks only. Details show the original zone once or both stored endpoint zones, the second date when different, and offsets to distinguish ambiguous clocks. The legacy end fallback is the original zone. No display prints fractional seconds. Drafts preserve the exact Instant and offset when untouched. Stored primary date and validation remain authoritative.

Sequence child Activity timestamps use the child's stored zone. Sequence-owned occurrence
and interval timestamps retain the root zone because those rows store no independent zone.
Deletion/tombstone visibility, identity, duration accounting, Statistics, paging and all
live-runtime/Plan timezone policies remain unchanged.

## Exact historical-overlap preflight performance exception

`overlapsCompletedHistory` remains the canonical exact in-database overlap predicate for completed standalone timed Activities: `started_at_ms <= proposedEnd` and `completed_at_ms >= proposedStart`. It uses the existing `(context_type, completed_at_ms)` access path, `EXISTS`, and short-circuit behavior; it neither loads History into application/UI memory nor performs an application-side History scan.

The frozen v1 schema has no interval-aware persisted access structure. Because valid historical Activities have no maximum duration, the predicate may examine an unbounded number of rows in a worst-case negative case: completion ordering can leave arbitrarily many later non-overlapping rows to test `started_at_ms`, while start ordering would analogously leave arbitrarily many earlier rows to test `completed_at_ms`. This is an explicit exception to the Parent's bounded/no-global-history-scan overlap-warning requirement. It does not permit a calendar cutoff, duration bound, false negative, or approximate overlap result.

A future schema/performance change may introduce an exact interval-aware persisted index (such as an R-tree-backed design). Until then, the current exact database predicate is intentional and must not be represented as worst-case bounded.

## Strict ExactDay scheduling and unchanged-target commands

New ExactDay scheduling input is the exact LocalDateTime, applicable ZoneId, and optional explicitly selected ZoneOffset committed by the command. Both Activity and Sequence creation and explicit rescheduling resolve that tuple again at the public command boundary using ZoneRules.getValidOffsets(), never LocalDateTime.atZone() default adjustment/selection or a trusted preview Instant.

New ExactDay local input must be exactly representable by the existing millisecond storage: its nanosecond fraction must be an integer multiple of 1,000,000. Form preflight and the public scheduling command conversion enforce the same policy for Activity/Sequence creation and explicit rescheduling before any durable effect. Finer fractions produce a specific localized, recoverable input error; they are never rounded or truncated. Millisecond fractions, including textual trailing zeros, retain their exact resolved Instant after persistence and database recreation. This admission rule does not revalidate an untouched existing absolute target or change the shared historical-time resolver, historical semantics, schema, or temporal source of truth.

Zero valid offsets rejects a DST gap. One valid offset resolves without selection, but any supplied offset must equal it. Two valid offsets require explicit selection of one of those offsets; absence returns ambiguity with both choices and an invalid or obsolete choice is rejected. Unsupported cardinality fails explicitly. Resolution exposes typed semantic outcomes suitable for later localized presentation. Invalid input produces no durable scheduling, snapshot-owned metadata, source, Recent, or linkage effects.

Persisted ExactDay scheduledAt is the authoritative absolute Instant, including existing seconds and milliseconds and legacy null creationZoneId. Reads never revalidate it as new local input. An explicit preserve-existing-schedule command accepts only the expected PlanActionIdentity and command timestamp, reloads the current Plan transactionally, and returns it unchanged without reconstructing local values or requiring offset selection.

Preservation and equivalent explicit rescheduling still enforce optimistic action identity, PLANNED status, absence of RUNNING/PAUSED linked root Execution, deferred Month actions, and command timestamp ordering. Invalid explicit temporal input is rejected before equivalence can produce success. FloatingDay equivalence is literal date equality; Week equivalence is literal weekStart equality; ExactDay equivalence is scheduledAt Instant equality regardless of proposed creation zone. Different target classes are never equivalent. An equivalent proposal returns the original Plan without executing a DAO reschedule update, retaining the original creationZoneId (including null), target precision, timestamps, identity, frozen snapshot, source revision, Statistics provenance, and all lifecycle/linkage facts. A changed device zone alone cannot revise the target.

A genuinely changed reschedule updates only the same Plan's target, creation-zone context for a new ExactDay target, and command timestamp within the existing transactional writer. It does not replace the frozen snapshot, source identity/revision, or unrelated durable facts and creates no reschedule-history record. Storage remains scheduled_instant_ms with no offset-choice column or schema change.

Production scheduling forms consume this strict resolution policy for preflight and retain the expected action identity as immutable existing-target provenance. Opening or dismissing a form is read-only. Submitting an untouched existing schedule dispatches the guarded preservation command, including after device-zone changes and for Instants with seconds or milliseconds omitted from the display. Any actual kind, date, or time edit permanently makes that form a new-input proposal, even if the visible value is subsequently restored. Overlap choices have no default; first/second labels follow the order of their resolved Instants, with visible UTC offsets. Edits to kind, date, time, or applicable zone clear the prior selection. Commands carry the exact local tuple and selected offset for authoritative repository revalidation.

New and edited ExactDay drafts capture and display one applicable device zone. Semantic invalidation and final submission both compare it with the current device zone. A mismatch clears offset authority and blocks submission until explicit review adopts the current zone for the retained local text; returning the device to the earlier zone does not silently clear that review requirement. Untouched existing targets need no zone review or overlap choice. Recoverable typed temporal failures keep the form editable and release the mutation lock without canonical mutation recovery. Stale or forbidden actions and unexpected persistence failures retain canonical recovery and never replay a mutation implicitly. Sharing the pure policy with historical-time handling preserves its parsing and manual historical Activity semantics.

### Plan optimistic-token admission and ephemeral form ownership

Accepted semantic changes through the Plan writer (changed reschedule, cancellation,
restoration, and frozen-snapshot replacement) must strictly advance `updated_at_ms`.
The command timestamp must be ordered and map to a later persisted millisecond than
its current token; otherwise the command rejects atomically before any write. No
synthetic timestamp or second revision source is introduced. Equivalent schedules
and guarded preservation remain write-free and retain their existing token. Terminal
fulfillment and runtime logical event timestamps retain their existing semantics.

Every creation/reschedule form receives a fresh controller-owned ephemeral UUID.
Edits preserve it; offset events carry it alongside the local tuple and input revision.
An event from a dismissed/replaced form is ignored and cannot authorize another draft,
including another source or another Plan with identical visible scheduling input.
This identity is never persisted.

Plan calendar visibility follows the top navigation entry, including PlanExecution
navigation, normalization, completion, and Back. Outgoing transition content does not
own lifecycle admission. Hidden reads and boundaries lose publication authority;
returning admits one fresh canonical projection and retains the selected date.

## First coded Plan UI scope

The older product-spec section 35 wording that makes Month selectable is narrowed for the first coded production Plan UI. Actionable production precision is Day and Week only.

- `PlanTarget.Month` remains valid durable domain and persistence state. Existing Month rows remain untouched and are not coerced into Day or Week reads.
- Add to Plan and reschedule must not dispatch Month writes.
- Month precision may be hidden or visibly disabled with a localized unavailable/coming-soon treatment.
- A Month scale or tab may exist only as a non-functional localized placeholder.
- Month creation, list/calendar/navigation/management, and reinterpretation remain deferred.
- Plan recurrence remains deferred.

## Start new statistics and Template revision

`Start new statistics from here` changes the Template's current `StatisticsSeriesId`, which is copied into future snapshots. It is therefore a semantic, snapshot-affecting Template change: the operation increments the Template revision exactly once in the same transaction that inserts the new Series and switches the Template pointer. Existing snapshots, Plans, Executions, and the old Series remain unchanged.

## Live Plan engagement and fulfillment

Stored Plan status remains only `PLANNED`, `FULFILLED`, or `CANCELLED`; v1 does not persist `IN_PROGRESS`.

A `PLANNED` Activity Plan is derived in progress while a linked top-level standalone `ActivityExecution` is `RUNNING` or `PAUSED`. A `PLANNED` Sequence Plan is derived in progress while its linked root `SequenceExecution` is `RUNNING` or `PAUSED`. This is a persistence/domain invariant derived from indexed `plan_entry_id` linkage, not process or UI state.

While engaged, the Plan cannot be cancelled, rescheduled, updated from its Template, or started again. It remains stored `PLANNED` until actual completion. Execution completion and `PLANNED -> FULFILLED` commit atomically using the Execution's logical completion timestamp. No-live quick completion creates its completed Execution and fulfills the Plan in one transaction without an intermediate live interval.

This prevents replacement of a Plan snapshot, target, or source revision beneath its running Execution. An explicit `End sequence early` makes a linked `PLANNED` Sequence Plan `FULFILLED` atomically with its fulfilling `SequenceExecution`; `PlanEntry.fulfilledAt` equals that execution's `endedAt`. The runtime domain transition only produces terminal `ENDED_EARLY`; the later repository transaction owns the atomic Plan update.

After any successful historical correction of a fulfilled Plan-linked terminal `SequenceExecution`, including structural `Close gap`, if the Sequence `endedAt` changes, the repository transaction must atomically set `PlanEntry.fulfilledAt` to that corrected `endedAt`. The same Plan remains `FULFILLED`, and its same `fulfilledSequenceExecutionId` continues to identify this Sequence; after success, `PlanEntry.fulfilledAt == SequenceExecution.endedAt`. Plan ID, target, precision, snapshot, source linkage/revision, and cancellation semantics remain unchanged. The Plan is never reopened or replaced. This rule applies only to Plan-linked Sequence correction, not standalone Activity correction.

## Standalone Activity historical mutation boundary

Canonical standalone correction requires a completed nondeleted Activity. For fulfilled Plan-linked Activities ordinary correction edits actual fields and the execution comment. Explicit reassignment under product §16.2 also permits a change of the performed Activity. Never change the Plan, snapshot it owns or its fulfillment time.

A completed standalone Plan-linked Activity may still be soft-deleted. Deletion preserves its execution identity, snapshot, values, StatisticsSeries identity, `planEntryId`, and historical facts while setting only the Activity deletion metadata. The linked Plan remains the same `FULFILLED` value: `fulfilledAt`, fulfilled execution/snapshot linkage, source metadata, and Plan timestamps are not rewritten.

## Past overdue Plans

The v1 resolution for the deferred Past-day question in product spec §14.6 is that passing time never reschedules, copies, cancels, fulfills, or otherwise replaces a Plan. An unfulfilled passed Plan remains its original `PlanEntry`, with the same `PlanEntryId`, target, snapshot/source linkage, and stored `PLANNED` status. `overdue` is derived read/presentation metadata only; v1 adds neither `MISSED` nor persisted `OVERDUE`, an overdue cache, nor any new Plan lifecycle state.

A passed `FloatingDay` Plan remains in the ordinary Daily projection for its stored `date`, where it is overdue while still `PLANNED`; reading a later Today does not synthesize a copy. A passed `Week` Plan retains its original Monday `weekStart`, remains available through the existing Daily Week projection for dates in that week, and is overdue once that week has passed; a later Today outside that week does not receive a copy. An `ExactDay` Plan retains its absolute `scheduledAt` Instant. Current-zone Daily placement may move that same Instant to another local-day bucket after a timezone change; this is placement, never Plan rescheduling.

Fulfilled Plans remain their original Plans in their original planned context and are never overdue. Existing cancellation behavior is unchanged. These rules require no schema, DAO selector, migration, or durable-state change.

## ActivitySnapshot StatisticsSeries foreign key

When non-null, `activity_snapshots.statistics_series_id` references `statistics_series.id` with `ON DELETE RESTRICT`. The column remains nullable for true one-off Sequence child snapshots without a per-Activity Statistics Series.

A non-null StatisticsSeries ID is durable statistical identity. It must not dangle while an executable snapshot retains it, including after the source Template is archived or hard-purged.

## Sequence child history deletion tombstone

Deleting a performed child ActivityExecution from terminal Sequence history is logical deletion. The child row, pauses, values, frozen snapshot, event timestamps, duration, timezone attribution, and ownership links remain durable; only `deleted_at_ms` and the child `updated_at_ms` advance. The same occurrence changes from `COMPLETED` to `DELETED_EXECUTION` without changing provenance or timing, and the Sequence root advances only its `updated_at_ms` history-mutation token. Sequence intervals, boundaries, duration caches, values, and an already-coherent fulfilled Plan remain unchanged.

Canonical Sequence History retains the tombstone occurrence and its Activity configuration but omits the deleted child detail. Canonical Activity Statistics exclude the logically deleted child while Sequence and global root-derived statistics remain unchanged.

## Sequence structural history removal

Advanced structural removal preserves the durable occurrence and child rows. The target occurrence keeps its identity, provenance, runtime position, and historical event timestamps, becomes `DELETED_EXECUTION`, and sets `is_deleted_from_history = true`; its child remains the same logically deleted execution. Removing an existing child-deletion tombstone does not rewrite that child's earlier deletion metadata. Structurally removed occurrences are outside the effective Sequence timing graph, so no retained Sequence interval may reference them and their hidden timestamps do not constrain corrected root boundaries or duration caches.

`Leave gap` preserves the root boundaries and every non-target occurrence, child, and interval exactly, while removing all target-owned intervals. The former contribution is therefore derived as non-active wall time by the existing interval-union calculator. `Close gap` requires a complete explicit final interval graph, final root end, and explicit timing/pause facts for the complete later performed occurrence suffix. The root end determines one earlier-only translation. Every retained interval owned by a later visible occurrence uses that translation, including a closed transition countdown whose owner remains `NOT_STARTED` or `SKIPPED`; those unperformed owners gain no timestamps or child. Every moved performed occurrence, child execution, and child pause uses the same translation while preserving identity and duration. Ownerless intervals must be supplied explicitly and may only remain fixed or join that translation. The command validates the final graph and never infers a best-effort transform from overlap or crossing facts.

## Archived Category option cannot be a new-snapshot default

Archived Template Category options are excluded when a new ActivitySnapshot is created. A Template Category default must therefore be null or reference a currently active option of that same Field at semantic commit time.

Archiving the current default option in one semantic commit must also clear the default or select another active option. Snapshot creation rejects invalid Template input and never restores an archived option by copying it.

## Folder deletion authorization and bind policy

An empty-Folder deletion is authorized only by its canonical repository writer. In the same database transaction that deletes the Folder, the writer verifies that it has no direct child Folder and no directly placed reusable ActivityTemplate or SequenceTemplate row, including archived Templates hidden from active Library presentation. A stale empty inspection is rejected without moving, archiving, or deleting content and never falls back to `Move contents`.

`Delete contents` derives the complete Folder subtree once, archives both Template kinds in chunks whose total statement bindings do not exceed the repository SQLite safe-bind count, and deletes the subtree within the same outer transaction. The current archive UPDATE reserves one binding for `deletedAtMs`, so each chunk contains at most `safe-bind count - 1` Folder IDs. Any archive-chunk or Folder-delete failure rolls back the complete operation.

## ActivityExecution completion reason at the v4 boundary

`activity_executions.completion_reason` permits only `NULL` and `MANUAL_HISTORY_ENTRY`. `NULL` represents ordinary current completion for timed and no-live Activities; `MANUAL_HISTORY_ENTRY` is reserved for explicitly backdated history creation.

Additional technical or Sequence-related completion reasons require a future frozen specification and schema change. They are not persisted speculatively in v4.

## Sequence Step execution-setting overrides

`ActivityConfigSnapshot.locallyModified` remains a whole-Activity-snapshot propagation flag. It answers whether the Step's Activity snapshot was locally edited; it does not mean that every Activity execution setting was explicitly overridden for that Step.

Version 1 therefore stores a narrow, typed per-Step execution-settings override record. This is not generic per-property Activity snapshot diff tracking. A null override means "no explicit Step override; continue through the Activity/Sequence inheritance chain." A non-null override means "the user explicitly chose this value for this particular Step." In particular, zero and false are explicit values rather than absence.

Step overrides are mutable SequenceTemplate semantic configuration. A committed override change increments the SequenceTemplate revision once together with any other semantic changes in the same Save, Apply, or Done operation.

When immutable SequenceSnapshot persistence is introduced, it must preserve the same Step override intent in snapshot-owned form, separately from the child ActivitySnapshot. It must not infer or flatten override intent from `locallyModified`.

## Sequence Step duplicate-and-move

Duplicating an existing Activity Step during one SequenceTemplate Save/Apply/Done creates a second physical Step, not a second reference to the same immutable snapshot. The duplicate receives fresh `SequenceNodeId`, `ActivitySnapshotId`, snapshot-Field IDs, and snapshot-Category-option IDs. It copies the source Step's frozen Activity values/settings, source Template and revision linkage, StatisticsSeriesId, source Field/option provenance, `locallyModified`, and explicit Step execution overrides exactly as frozen at duplication time. The source must be an ActivityStep already owned by the Sequence being committed; a Repeat, foreign node, or unknown node is rejected. The original Step remains unchanged and the two Steps are independent owners after commit.

Duplication never rereads or refreshes from the mutable ActivityTemplate. An unmodified linked duplicate remains independently eligible for normal linked-snapshot propagation; a locally modified duplicate remains locally modified and is skipped by `ONLY_UNMODIFIED`. Whole-Repeat duplication is not part of this rule.

## SequenceSnapshot foreign keys and frozen overrides

`sequence_snapshots.statistics_series_id`, when non-null, references `statistics_series.id` with `ON DELETE RESTRICT`. This preserves the Sequence's durable statistical identity after its source Template is hard-purged.

`sequence_snapshot_nodes.activity_snapshot_id` references `activity_snapshots.id` with `ON DELETE RESTRICT`; the referenced immutable Activity snapshot is reused rather than copied. Frozen explicit Step override intent is stored in `sequence_snapshot_step_overrides`.

## Sequence occurrence completion reason

`sequence_occurrences.completion_reason` permits `NULL`, `NATURAL_TIMER_END`, `MANUAL_FINISH`, `ADVANCED_TO_NEXT`, `JUMP`, and `SEQUENCE_ENDED_EARLY`.

- `NATURAL_TIMER_END` means the Timer reached its valid finishing boundary.
- `MANUAL_FINISH` means the user explicitly completed the current Step normally.
- `ADVANCED_TO_NEXT` means an already-started current Step was finalized by advancing to the next Step.
- `JUMP` means an already-started current Step was finalized by jumping to another occurrence.
- `SEQUENCE_ENDED_EARLY` means an already-started current Step was finalized while its parent Sequence ended early.
- `NULL` means the reason is not applicable, unavailable, not yet known, or not specific enough for historical/technical data.

An untouched skipped occurrence has `status = SKIPPED` and `completion_reason = NULL` because it was never started. These Sequence-specific technical reasons are not persisted in `activity_executions.completion_reason`; a normal Sequence-child ActivityExecution keeps that value `NULL` under the existing v4 contract.

Future occurrence reasons require a domain code, a later migration of the SQL `CHECK`, and mapper/tests. The persisted `TEXT` identity does not need redesign.

## Repeat iteration persistence

`sequence_occurrences.repeat_iteration` is 1-based. Repeat ×N persists iterations `1..N`, never `0..N-1`; Repeat ×3 therefore stores iterations 1, 2, and 3.

## Runtime Sequence occurrence cardinality

A single SequenceExecution supports at most `MAX_SUPPORTED_RUNTIME_OCCURRENCES = 10_000` materialized occurrences. New Sequence authoring commits reject a greater total. The start/materialization boundary independently computes the total from frozen top-level Steps and Repeat child counts with checked `Long` arithmetic, and rejects a greater total before generating occurrence IDs, allocating occurrence collections, iterating Repeat instances, or persisting runtime state. This is a technical runtime limit only: Repeat provenance, identity, 1-based iteration, runtime position, and the persisted `repeat_count INTEGER` schema remain unchanged. Existing persisted Templates, snapshots, Plans, and migration-originated configurations may remain representable but are rejected normally if started above the bound.

## Live-runtime countdown boundary

Activity/Sequence pre-start countdown is a preflight state outside durable Execution runtime in v1.

- A Sequence's effective first-Step countdown is its explicit Step override, otherwise `sequenceStartCountdown`.
- That countdown occurs before `SequenceExecution.startedAt`; the SequenceExecution and `active_session` row are created only at the actual Sequence start boundary.
- A standalone Activity's `startCountdown` likewise occurs before its RUNNING ActivityExecution is created.
- Process death during preflight cancels the countdown because no Execution or `active_session` exists yet.

This does not apply to inter-Step countdowns. A transition countdown inside a running Sequence is persisted and recoverable. V1 does not add a `COUNTDOWN` active-session state or a not-yet-started live Execution.

## Live Sequence interval classification

V1 classifies live Sequence intervals as follows:

- timed current Step: `ACTIVE_STEP`;
- No-live current Step with `noLiveTimeAccounting = ACTIVE`: `ACTIVE_STEP`;
- No-live current Step with `noLiveTimeAccounting = PAUSE`: `STEP_PAUSE`;
- explicit Sequence pause: `EXPLICIT_PAUSE`;
- Auto-advance OFF without a current Step: `IMPLICIT_IDLE`;
- inter-Step countdown: `TRANSITION_COUNTDOWN`.

Every runtime-created `TRANSITION_COUNTDOWN` interval points through `occurrence_id` to the next occurrence whose start is being counted down. Pause/resume/recovery derives the countdown target and consumed duration from these intervals; no separate pointer or `remaining_ms` cache is stored. `STEP_PAUSE` currently means No-live-as-pause only; the deferred advanced pause-behavior setting is not inferred.

## Android runtime scheduling boundary

File-backed Room writes use SQLite `synchronous=FULL` on the writer. Apply the setting each time the database opens, including after an upgrade. A visible completion must not be acknowledged while its only record is waiting for a later WAL checkpoint. This applies to the single transaction for a notification command, including both sides of a switch. The extra sync is per transaction. It never runs on each clock tick. Keep Room's journal policy, shared database ownership, migration chain and in-memory fixtures unchanged. Actual persistence still depends on the storage stack honoring flushes.

Android runtime recovery uses no foreground service, wakelock loop, repeating alarm, or WorkManager polling. Persisted Activity and Sequence state remains timestamp-based: durable `active_session` and Execution state are authoritative, late platform delivery never replaces a calculated logical event timestamp, and reconciliation after process death or background delay is deterministic.

While the process exists, the next deterministic live deadline is also armed as one boot-local, monotonic, elapsed-realtime-based one-shot. It does not poll or keep the process alive. The external `AlarmManager` alarm remains the advisory background/process-death backup, and both signals pass through the same stale-deadline validation and durable reconciliation boundary.

Without a foreground service, Android does not guarantee timely delivery of every rapidly recurring short deadline while the process is dead or the device is deeply idle; allow-while-idle alarms may be throttled. The v1 guarantee is exact durable state after reconciliation, best-effort timely background wake and feedback, and precise in-process live transitions—not that every sub-minute Sequence boundary wakes a deeply idle device. If product requirements later demand interval-timer-style screen-off feedback at every short boundary, a foreground-service strategy must be evaluated separately.

In-process display progression uses an immutable baseline built from a wall/`elapsedRealtime()` anchor that includes deep sleep and is discarded on process death, reboot, or a wall/timezone-change broadcast. Baseline construction may inspect persisted history once; each display tick uses only the current monotonic value and O(1) checked arithmetic. Only epoch timestamps are persisted. `BOOT_COMPLETED` recovery runs after credential-protected storage is available; `LOCKED_BOOT_COMPLETED` is intentionally unsupported.

When exact-alarm special access is unavailable, the adapter uses one `setAndAllowWhileIdle()` `RTC_WAKEUP` fallback. Delivery may be delayed, while later reconciliation still persists exact logical event timestamps. No background component opens Settings or requests notification permission.

Deadline feedback is a non-durable effect. Alarm and user-present foreground recovery, including foreground process start, emit at most the latest applied semantic deadline from that bounded reconciliation; earlier catch-up events are suppressed. Boot, app update and time-change recovery reconcile and reschedule without sound or vibration. Android may remove the active notification when replacing the APK. The non-exported recovery receiver handles only this app’s update (`MY_PACKAGE_REPLACED`) through the existing silent reschedule path. Re-read the persisted slot even on a cold start, refresh the next deadline and restore the permitted current notification without opening an Activity. A missing or finished slot cannot restore the previous controls.

Under Option B, each accepted sound-enabled deadline requests at most one playback of the current Android system-default notification cue. The existing frozen Activity and effective Sequence/Step sound settings remain authoritative. Playback is best effort, and the exact audible tone depends on the device and its current Android configuration. V1 has no in-app sound selection. Silent mode, Do Not Disturb, and system-disabled audio are respected. Vibration uses the platform vibrator API and is attempted independently when enabled. Runtime notifications remain silent.

### Android runtime authorization policy

- **N2 — Предложить при первом использовании таймера.** At the first relevant accepted live Timer use, explain and offer the applicable Android notification runtime permission if authorization is missing. A standalone Activity qualifies when its live Timer actually starts. A Sequence qualifies when its current effective occurrence starts as a live Timer. Browsing, selection, historical entry, rejected starts, cancelled preflight, and starting a Sequence whose Timer is only a future Step do not qualify. This is one contextual first-use opportunity, with no recurring automatic prompts. Declining leaves tracking in progress.
- **E1 — Только из настроек LifeTracing, по нажатию пользователя.** Exact-alarm special-access authorization is initiated exclusively by an explicit user action in LifeTracing Settings. The contextual Timer offer concerns only notification runtime permission.

The first accepted Timer use permanently skips N2 if notification authorization is already granted or an ordinary Android permission request is unavailable. On API 33 and later, a cold background start with missing authorization and prior ordinary request submission also permanently skips N2 when no Activity can check the current rationale. LifeTracing Settings remains available. An applicable offer reached in the background waits for a foreground Timer interaction. An explanation that the user has neither answered nor dismissed can be restored after Activity recreation or process loss. User dismissal, decline, or submission handles the opportunity for the installation.

The N2 marker is a single atomic installation-local file excluded from backup and device transfer. Clearing app data removes it. A missing file means unseen, a pending marker records committed qualification with an unanswered opportunity, and a handled marker closes N2. Notification authorization and ordinary request history have independent owners. The application updates N2 after the Room commit, independently of runtime coordination. If a read fails, presentation waits for a successful read and the process retains at most one first-use candidate.

Decline, dismissal, and a successful Android submission claim settlement immediately. The process runtime graph owns one IO write through completion, including across Activity or route disposal. A settling explanation accepts no further actions, and another surface cannot admit a duplicate. A failed write preserves the decision in the process and allows one retry per foreground window recovery or later Timer observation. There is no background retry loop. Process loss after the Room commit and before the initial marker write can lose qualification. Process loss after an explicit choice or a platform submission and before the handled write completes can leave an earlier marker on disk, as can loss after a write failure. The next process uses the marker it can read. Room, platform submission, request history, and N2 storage have separate commit boundaries.

Standalone writers qualify from the frozen snapshot accepted by the live Activity transaction, including Start options, one-off and Plan-linked starts. Sequence writers qualify from newly inserted timed children and their frozen Activity snapshots. This covers the initial current Step, Daily and expanded Step commands, and reconciliation in a command or recovery. Countdown targets have no timed child before entry. Make Next, deferred Do Again and deferred Runtime Add qualify once their occurrence enters. A Runtime Add savepoint rollback discards evidence from that add, while an independently committed reconciliation can still qualify. A child that finishes within the same reconciliation still counts. The observer keeps at most one candidate per write and dispatches after the outermost commit.

Today in Daily and the expanded live Sequence are the foreground presentation surfaces. The Activity publishes immutable rationale and foreground evidence to the post-commit observer. An existing Activity without fresh rationale supplies unknown evidence, including while it is stopped. Each navigation visit has its own identity. Daily date selection and temporal refresh synchronously replace the Daily visit when the selected date or its relation to today changes. Returning to Today starts a fresh visit even though the navigation destination is the same.

The launcher and Plan execution bridge the owned committed result to Daily by matching its execution identity to the Timer evidence, including when the Timer finishes before the first runtime render. Expanded Sequence terminal routing can bridge accepted evidence for that same execution. A pending opportunity can also be admitted through a key-based read of the current Timer. The read remains provisional through the first applied explanation and must still match the current visit, Activity window, opportunity and runtime publication. Unknown capability, a busy authorization controller, and lack of window focus cannot save a provisional decision for later use.

An unanswered explanation that reached the UI remains eligible on the same visit when a Timer naturally completes. Configuration recreation retains only that explanation's opportunity and destination identity and, for Daily, its temporal context. The replacement obtains its own focused window and rechecks capability. Navigation away, Daily temporal departure, or an ordinary Activity stop retires the visit. Process reconstruction reads the installation marker and waits for a current Timer interaction or matching newly accepted Timer evidence.

The in-window explanation owns pointer, keyboard, accessibility and Back actions while presented. An underlying gesture keeps the input generation from its first press and cannot act after the explanation has taken ownership, even if it closes before release. Confirmation belongs to the explanation, navigation visit, and focused window. It rechecks current ownership and request routing immediately before Android admission. A known inapplicable request closes the opportunity. Unknown inspection or another pending authorization hides the explanation and releases underlying input. Equivalent capability refreshes preserve the current explanation. A failed launch exposes the localized failure and allows a new choice while ordinary request remains applicable. When settlement is claimed, the explanation releases input and the process graph reserves the decision through the write boundary. Contextual admission can launch only the notification runtime permission request. Canonical reconciliation continues during presentation, and keyboard focus returns to a control on the current surface.

Both authorizations are optional platform capabilities and independent of execution command validity. Authorization UI is foreground-only. Background reconciliation continues from persisted state and never initiates authorization UI. Notification permission, app and channel enablement, and sound/vibration feedback are separate concerns. Exact access allows requesting exact background scheduling. Delivery remains subject to Android's timing constraints, and reconciliation still determines the logical deadline timestamp.

LifeTracing Settings uses current Android facts for both capabilities. On API 33 and later, missing notification permission offers an ordinary request when Android advises showing a rationale or LifeTracing has no local record of a submitted request. After a submitted request with no rationale, Settings offers the Android notification page. A dismissal can leave both platform facts unchanged. This routing hint survives Activity and process recreation, stays local to the installation, and is cleared with app data. It conveys no authorization and is independent of the N2 first-use opportunity. Results and returns trigger a fresh read. Android result payloads convey no capability or runtime command.

An Activity replacement reconnects the saved result registration under the same interaction key. AndroidX launch tracking can route a later result but provides no public evidence that the corresponding Android UI still exists. Unregistering an in-flight launch detaches its callback while AndroidX may retain its routing key. LifeTracing preserves a pending interaction across resume and recreation. When LifeTracing Settings has foreground window focus, the initiating capability's **Check again** action can retire a result that has not arrived and refresh platform facts. Another authorization launch requires a separate deliberate action and a fresh key. An obsolete result has no authority over the current interaction. Launch failures remain visible in the initiating capability section even if current facts remove or replace its action. A deliberate check, a subsequent accepted authorization action, or Settings re-entry clears the failure. Keyboard traversal or another Settings action transfers focus ownership to the user's current interaction.

An accepted result, a deliberate pending recovery, or a foreground return that observes a capability change can request advisory synchronization from the runtime coordinator. It reads the active runtime inside the existing admission and serialization boundary. It can replace the single Android alarm for a future canonical deadline or clear the slot if there is no canonical deadline. An already due deadline remains eligible for ordinary delivery and reconciliation. Authorization-only synchronization leaves the local one-shot, clock and display baselines, and semantic generation to their established owners.

The Activity boundary retires obsolete result callbacks and coalesces observations of the same authorization interaction. A deliberate pending **Check again** requests a fresh advisory synchronization even when it reads the same facts as an earlier observation. A **Check again** outside a pending interaction uses the ordinary changed-capability synchronization when inspection recovers different facts. Foreground, boot, time-change, exact-alarm recovery broadcast, and stale-deadline handling retain independent recovery responsibilities. When paths overlap, replacing the single alarm or notification slot is bounded and does not create another scheduler. A prior platform request gives no evidence that Android still holds the slot. Inspection, scheduling, cancellation, and publication failures remain advisory. Canonical transitions, display baselines, semantic generation, and independently eligible sound and vibration proceed under the ordinary runtime rules. The exact-alarm recovery broadcast may reconcile silently. Foreground and valid deadline delivery retain their existing newly applied feedback policy.

Authorization-only notification synchronization publishes the current silent runtime state when delivery is available. With no active runtime it clears only the active projection in the app's runtime slot, identified by its explicit marker or the legacy ongoing flag. A terminal completion already in the slot follows its existing lifecycle. Authorization synchronization never posts or replays a completion.

### Active notification and bridged controls (preview)

When authoring renames a linked Activity, including through a Step's source action, refresh the visible execution and its posted notification from the current session. This label change preserves timers, target versions, open field drafts and pending commands. An open live editor cannot retarget a draft to a changed execution after a remote command. Close an unchanged editor, or keep unsaved input visible and read-only with an explicit warning until dismissal. It has no scheduling, measurement or deadline feedback effects.

On a system locale change, refresh the localized state and controls of an already posted active notification from the current session. This presentation change leaves stored names, execution facts, scheduled deadlines and completion alerts intact.

Use the existing silent channel and a single notification ID. Android can silently discard rapid notification updates. Only a pending visual update may be superseded by a newer state. Recheck delivery permission before the framework call, cancel obsolete pending controls immediately, and preserve a queued terminal alert on a no-session refresh. Any short delivery wait belongs outside the mutation gate and within the asynchronous receiver lifetime. Never throttle durable commands, deadline scheduling or sound and vibration feedback. An active projection is dismissible and eligible for the companion phone's Wear OS bridge. Neither local-only, ongoing nor no-clear flags are required. A private, immutable dismissal intent may restore a still-current projection. A completion has no active marker, actions or dismissal recovery. Explicit notification commands reach the same in-process admission gate as the UI and alarms, including after a cold process start. Only a direct content intent opens the Activity. The phone may shorten action labels and omit the optional third action if space is limited. The Wear OS action list retains the full ordered set with unabridged labels. Both lists use the same immutable PendingIntents. Background actions never request permission, start an authorization UI or bypass the system keyguard.

Bind each immutable action to the captured runtime identity, including execution and session versions, current occurrence, child and countdown where present. Its PendingIntent identity must differ after a transition. Validate the target, reconcile elapsed logical boundaries, revalidate the same target and eligibility, and apply the normal execution command within the database transaction. An obsolete action cannot change a later step, even in a repeat of the same template. A newly applied deadline retains its one eligible signal. Dismissal, resynchronization and stale input do not replay feedback. Reading the notification is not evidence that the live slot is still occupied.

Switch completes the current standalone activity or the actual final running step and starts an ordinary one-off loss stopwatch at the same instant, in one transaction. It never enables continuous measurement or makes that stopwatch an automatically generated idle interval. Stopping continuous measurement affects only its own automatically started execution. The same replacement operation used in the app preserves the stopwatch's original start.

Opening a notification targets the current execution. A newer navigation action such as Back supersedes the open request even if the UI has yet to observe the intent. Repeated taps cannot stack duplicate details or reopen a screen the user has just closed.

The main running duration uses the Android system chronometer with a baseline derived from execution facts and pauses. Refresh on semantic changes, including a timer crossing into overtime, without a per-second publisher. The platform clock and local duration input are separate from the shared human-readable duration format.

### Statistics Room ownership in the Android runtime graph

`LiveSessionRepository.create(context)` opens the graph's Room instance for `lifetracing.db` using the application context. Both production Statistics controller factories use `StatisticsRepository.create(live)` and share that same instance. This avoids a second Room open of the same file during startup and locale recreation, the path associated with the observed API 31 SQLite lock in S2. Statistics holds a reference to Room and has no close authority or dependency back to the live repository. Activity and locale recreation retain the process graph. Statistics uses Main for controller publication and IO for blocking Room reads, under the graph's job. The isolated runtime fixture cancels and joins that job before closing its database, so in-flight Statistics reads remain within the database lifetime. Direct Context factories and explicit test databases retain their existing isolation.

Statistics overview, Series detail, and their other canonical reads keep the same Room transaction boundary, queries, and history eligibility. Physical reopen coverage reads the same committed overview and detail through a replacement shared owner and exercises runtime commands after reading. The concurrent Statistics fixture uses the shared factory for the transactional reader and retains a separate, explicitly owned writer connection.

## Daily and Plan temporal projection ownership

Canonical Day/Week reads capture one effective ZoneId and query timestamp. The resulting ephemeral calendar context governs half-open local-date Instant windows, ExactDay placement/time/UTC offset, overdue, Daily today/active eligibility, and week density. Application callers may supply the captured zone with the query; direct repository callers capture the provider once. Canonical results retain that context. ExactDay rows carry the actual occurrence offset in that zone; ordinary calendar clock labels include it, and equal local clock labels order by absolute scheduled Instant before stable identity. Creation-zone context is never a display-offset authority.

Visible controllers serialize request admission, calendar navigation, route lifecycle, final read publication, and boundary arming. Publication requires the current request, selected calendar context, semantic generation, and effective zone. Obsolete successes and failures cannot replace newer state or re-arm boundaries. Hidden routes cancel their one-shot boundary and invalidate pending reads; re-entry reads current context while preserving the selected date. A delayed projection crossing midnight or an ExactDay strict-overdue boundary schedules an immediate one-shot reread using its captured boundary. System-time/timezone and foreground signals continue through the existing runtime coordinator, including without active runtime.

This changes only read-time metadata and publication: no target, snapshot, lifecycle, linkage, historical attribution, Statistics identity, or stored timestamp is rewritten, and no migration or temporal cache is introduced.

## Exact individual Number Field aggregation (S2)

Database schema v0.6 sections 26.4 and 44 describe ordinary integer SUM and application
median computation. For individual Number Field Statistics, signed scaled Long inputs
require exact BigInteger totals even beyond either Long boundary and through mixed-sign
cancellation. SQLite SUM(number_scaled), TOTAL and floating AVG cannot supply that total.
The S2 reader instead counts set bits at all 64 positions, reconstructs the signed
two's-complement sum in BigInteger, and selects at most two exact ordered median values
in SQL. All facts remain within the existing repository read transaction. Statistical
eligibility, stable source Field/Series identities, scaling, missing/coverage and
original-zone date attribution are unchanged. No schema/index change.

## Exact grouped Number Fields in Series Detail (S3)

Series Detail applies the same S2 arithmetic/validation to grouped stable source
Field summaries. SQL returns one fixed-width row per recorded Field, containing count,
min/max, integer-storage validation and the 64 decimal bit counts. Kotlin reconstructs
exact signed totals through ExactNumberSummary and ExactSignedLongSum.

Individual Number Field reads retain their bounded source-Field/value probe and exact
scalar ordered selection. The probe stops at twice the selected eligible execution/value
candidate count Q plus one; it includes unused metadata through LEFT JOIN. Reaching the
sentinel selects execution-first access, protecting tiny new Series and narrow periods
from large old lineages. Otherwise Field-first access protects exclusive dense/sparse
lineages. Unrelated global history cardinality never gates the choice.

For P populated Fields, Series Detail first allocates each Field an equal probe capped at
min(floor(2Q / P) + 1, candidateLimit(Q)), using the existing saturated individual bound
candidateLimit(Q) = min(2Q + 1, Long.MAX_VALUE). Every Field is inspected independently
of display-name order or another Field's saturated lineage. If more than three Fields
remain unresolved, a second fair stage tests the capped candidate's existence with
LIMIT 1 OFFSET (cap - 1). Its cap is min(floor(kQ / P) + 1, candidateLimit(Q)), where
k is 10 for up to sixteen unresolved Fields and 15 for larger sets. Both stages use the
original P denominator. The second stage walks at most its cap, including unused
metadata; it does not count or return the preceding candidates. Combined probe visits
are bounded by 17Q + 2P. Admitted lineage cardinalities total at most 15Q, and scalar
median SQL may traverse each lineage twice. These cost allowances retain moderately
shared lineages without unbounded independent execution-first scans. Admitted Fields
keep scalar Field-first reads. Up to three unresolved Fields use execution-first scalar medians directly.
For 4..16 unresolved Fields, try at most three shared rank passes, retaining resolved
results, then finish any remainder with scalar ordered selections. This keeps the cheap
three-pass duplicate-heavy path while bounding repeated traversal on broad signed values.
Larger unresolved sets also stop after three shared rank passes, retaining resolved Fields.
Completion uses the post-trial unresolved count: at most sixteen remaining Fields use
scalar ordered selections, regardless of the starting count. Only larger remaining sets
use exact magnitude/byte histograms rather than up to 65 full rank scans.
The first histogram partitions signed integers at negative/positive powers of two and zero
(128 bins, with zero and one individually represented). Each bin returns only count and
extrema. Locate both adjacent median ranks cumulatively; a rank at a bin edge is its
minimum/maximum. Unresolved adjacent ranks share at most one bin per Field. Subsequent
histograms restrict each Field to that bin and partition the highest differing byte.
All remaining Fields share one byte shift per pass, removing at least eight bits from
the maximum unresolved width. At most eight byte passes follow the magnitude pass.
No floating-point arithmetic, SQLite SUM, window functions, sample cursors or persistent
intermediate state are used. The fixed traversal bound is three trial plus nine histogram
passes, not a general relative VM-work bound for arbitrary distributions.

Rank and histogram queries start at the selected execution/value subset. Balanced binary
CASE lookup of opaque UTF-8 hex source IDs costs O(log P) per candidate and uses only
four period/Series binds. Each histogram returns at most 256 count/extrema rows per
unresolved Field. Application state/rows are O(256P), independent of execution/sample
cardinality Q. SQLite GROUP BY may use an ephemeral native B-tree over selected values;
this ordinary exact aggregation is bounded by O(Q log Q) per pass, never P independent
full execution scans. For at most sixteen Fields, existing bounded scalar completion
remains. Indexed probes and admission allowances above are unchanged. See the W1 signed
boundary section in docs/implementation/statistics_pr37_review_evidence.md for measured
SQL VM work and plan evidence; earlier crossover measurements are fixture observations,
not general bounds.

Empty catalog Fields retain the canonical empty distribution and the containing Series'
execution denominator. Category/Text, source/snapshot provenance, eligibility, ordering
and period semantics are unchanged. All summaries, probes and rank passes remain in the
complete Series Detail Room transaction. There is no schema, index, cache or durable-state
change. Query count can scale with populated result Fields, never executions or samples.
See docs/implementation/statistics_pr37_review_evidence.md for current evidence;
docs/implementation/statistics_number_s3_evidence.md preserves earlier S3 evidence.

## Authoring no-op comparison and materialization order (S4 decision, 2026-10-23)

Opening an Activity Template and saving unchanged, or editing and restoring the saved
values before Save, is a no-op: neither revision nor Template or Field modification
timestamps change. Incidental in-memory ordering of Fields or Category options is not
an authoring change. The shared Activity/Sequence authoring comparison matches these
objects by stable identity and compares their persisted positions, semantic and
presentation values, and archived/deleted lifecycle flags. Equal objects materialized
in a different list order remain NO_OP. Changed persisted positions or actual value or
lifecycle changes retain the existing semantic/presentation revision policy.

This clarification does not change identity allocation, persisted ordering, writer
transactions, optimistic concurrency, snapshot propagation, historical immutability,
or StatisticsSeries provenance.

## Sequence Number authoring input authority (S4C1, 2026-11-05)

Sequence-level Number Fields and Step ActivitySnapshot Number Fields use the existing
Activity editor default/precision interaction policy. Editor-owned raw text is input
state, not a persisted Number value. A rejected default or precision literal remains
visible and blocks Save, Apply, Done and every Step source command, including direct
controller admission. It also participates in dirty Back admission and manipulation
Undo/Redo/Discard. Missing defaults remain distinct from explicit zero; signed scaled
Long storage remains fixed at 1/1000. Raw validation text never enters Room.

The Activity, Sequence and local step editors share the number and precision input policy, including validation before immediate use from an embedded editor. The history extension review presents the exact proposed scaled value with its unit. Display precision applies to normal readouts. Clearing and restoring a recorded answer within the draft retains its stored number or category identity. Restoration requires an actual previous answer.

A valid blank/0–3 precision proposal revalidates the current visible default literal
at that precision. It retains that literal and the last valid semantic default when
revalidation fails; there is no rounding or truncation of proposed defaults. An
invalid precision proposal retains its exact text and leaves semantic precision and
default unchanged. Correction or explicit re-entry of the original accepted input
restores eligibility subject to the existing clean-draft/source guards.

Raw ownership follows Sequence Field identity, or Step plus ActivitySnapshot Field
identity and source provenance, with distinct default/precision keys. Movement does
not change ownership. Removal, type/unit replacement and canonical publication retire
obsolete keys. Manipulation restoration restores the corresponding recorded raw state.
A single native raw/semantic change is a single history operation. Existing nullable
Short Comment deltas, source recovery, snapshot ownership, revisions and writer
transactions are unchanged.

Presentation may index the current bounded immutable draft and reuse that view for
identity/context lookup. Native liveness inspection must not repeatedly traverse the
complete Sequence. The index is presentation state; command execution continues to
resolve canonical current identities under the controller lock.

## User-facing records and checkbox entry

Use titles, dates, step positions, repeat iterations and interval times to identify records in the interface and in spoken accessibility descriptions. Keep database identifiers in navigation and internal matching. The Day, Plan, Statistics and Library tabs share the primary navigation. Launcher creation follows the December 5 atomic save policy below.

An Activity checkbox is a preset for a two-option Category. An unchecked default selects the No category option and therefore records an answered value. Yes selects the other option. Explicitly clearing a default or a recorded value represents missing data. History and Statistics retain the existing Category identities and missing-value semantics.


## Daily navigation and execution comments

Daily is the history entry point. Past dates show completed records. Today places completed records below active and planned work. A record opens its detail directly. Compact rows use local clock times. Details show the event date and original zone, with a second date when an interval crosses midnight.

The running or paused standalone activity card opens a local editor for the start time, actual values, execution comment and comments on every recorded pause. A live start change updates the existing execution with its original zone and keeps the active session pointer, fields, closed and open pauses. Check its version and reconcile the corrected deadline in the same transaction. A logical finish before the command timestamp retains that deadline as completion. No edit may move an automatic finish across a recorded pause. A comment replacement preserves the frozen template and plan. Finishing a linked activity fulfills the original plan and keeps the actual execution values. Sequence history comments belong to a single execution or occurrence, including when one activity appears several times. Saving an empty comment explicitly clears the inherited text.

After a planned Activity is completed, its history detail allows editing the actual field values and the execution comment or explicitly selecting the performed Activity. Its timestamps and the fulfilled Plan Entry retain their original values.

### Corrections during live tracking

Replacing a standalone Activity reuses its execution identity, original start and actual pauses. The selected Activity provides its frozen configuration, actual defaults and statistics series. A plan for the original Activity becomes available again. A no-live replacement records an instantaneous completion at the original start. A finish-at-zero Timer uses its logical deadline.

Returning to the previous performed Step restores its original occurrence and actual values, puts the abandoned Step back in the queue and attributes the intervening time to the previous Step. Actual explicit pauses remain pauses. A restored Timer already at zero may continue in overtime until manually advanced. These operations do not create edit-history events.

Each explicit pause can carry an optional comment. The active pause timer measures just the current pause. Completed pause comments are part of the historical details.

## December Preview

Day shows pending plans and completed roots in separate sections. Sequence wall time includes pauses and waiting. The launcher offers backdated live starts with a blank end and manual history with an explicit end.

History groups organize consecutive standalone completed activities on one history day. They measure elapsed time from the earliest start to the latest completion, including gaps. Groups may contain whole groups or be created wholly inside an existing group. At most three groups may surround a leaf, and boundaries cannot cross. Each group is a completed performance of a selected or newly created library Activity. Its frozen comment and actual custom fields can be edited independently. A group contributes its elapsed span to its Activity series. The global execution count includes group and member performances. Global tracked time includes the original activities once. Inserting an intervening unrelated execution hides a group while its members are no longer consecutive.

Continuous measurement is opt-in. An idle interval of one minute starts a normal stopwatch named «Потеря времени» at the beginning of the interval. Finishing it restarts the grace period. A paused live activity or waiting sequence occupies the live slot. Disabling the setting ends only the automatically started execution. At five hours from its original start that execution ends and measurement switches off. Recovery applies these boundaries at their logical timestamps.

### Preview input and local sequence steps (2026-12-04)

Saving a newly authored local step creates a reusable library activity in the sequence save transaction. Its frozen step configuration links to that source and statistics series. Discarding the draft creates no library entry, and subsequent structure-only saves retain the original link. Older source-less frozen steps retain their identity.

The start-options form initializes its comment from the reusable activity. A change, including clearing that comment, applies to this performance. Live sequence comments belong to the execution or a specific occurrence, including repeated uses of the same step. They remain available after completion.

When a live start from the launcher or a Plan encounters an occupied slot, show the current root with its Day clock and keep primary navigation available. Explicit confirmation finishes that Activity or ends that Sequence early and starts the selected destination in one transaction. Confirmation applies only to the displayed root execution. The existing countdown, frozen Plan linkage, time-entry validation, and post-commit Timer notification rules apply.

Date/time controls present localized calendar and clock wheels. Confirming an unchanged time preserves the stored precision. Statistics display whole seconds with unit labels, while calculations retain the stored precision.

### Editing completed Sequence steps (2026-12-04)

Standalone history edits address existing pauses by their stable IDs in saved order. Validate all final endpoints together before updating any row. A terminal pause shares its end with completion. Legacy pauses have instants and no independent zones. Render them against the original zone, and preserve the end zone at completion. Update the duration cache with the revised intervals. A comment-only correction preserves precise instants, zones, IDs and order. Explicit Sequence pause annotations follow interval IDs and participate in the same atomic draft as Step comments and fields.

The completed Sequence detail orders performed steps and separately recorded pauses, waiting and countdown intervals by their historical start. Unperformed occurrences retain their status and runtime order. Each step opens its own local editor. Applying that editor stages its comment, actual frozen-field values and endpoints in the Sequence draft. Saving the Sequence commits all staged changes in one transaction with its existing revision check.

The step editor admits temporary overlaps. Saving changed times requires a disjoint final classification timeline and disjoint performed steps. This rule applies to edits through the step timeline. Existing overlapping histories remain readable with their recorded interval-union totals. Root boundaries derive from the earliest and latest retained facts when time changes. A gap stays unclassified unless the user explicitly enters a pause. Timed child bounds follow the occurrence, including its original timezone attribution. No-live children retain completion-only timing.

### Launch, live tracking and history (2026-12-05)

Catalog searches share one compact input. Starting a timed Activity or Sequence and marking an untimed Activity are distinct actions. Launch options stay one tap away and organization stays on long press. A new Activity or Sequence created in the launcher is used at submission. Saving it in the Library is an independent choice, enabled initially. Every newly authored step has its own initially enabled Library choice. A cancelled draft or launch creates no Library objects. Selected creations and execution start or completion commit atomically. An unsaved Sequence has no reusable Sequence series.

Day opens historical entry and planning forms at the selected date. Active Activity and Sequence cards retain elapsed pauses and performed steps in chronological order, mark the current step and show the upcoming step. A secondary wall clock appears when it adds information to the current clock. A step's elapsed span and its child's tracked duration have different meanings for no-live activities.

History opens directly into explicit editing. A step edit belongs to its Sequence draft. Deleting a whole terminal Sequence logically removes that execution and its children from history and statistics in one transaction. Its fulfilled plan retains its linkage and fulfillment. Historical step replacement keeps the performed interval and pauses, snapshots the selected library Activity and its defaults, and changes its Activity series. Converting a step to a pause records a visible pause and preserves later bounds. Closing the gap moves the later suffix under the existing timeline validity and plan-fulfillment rules. Existing historical child tombstones remain readable.

New completed timed executions can record the time zone observed at the logical end separately from the start zone. This applies to standalone executions, sequence roots and performed children. Existing rows and logical deadlines without known end-zone provenance use the original zone for display. A later device observation cannot establish the zone at an earlier deadline. Historical correction interprets each endpoint in its own stored zone. Primary local-date attribution continues to follow the original event.


### December 27 preview decisions

For Activity display names, resolve the linked source by ID (including archived sources), falling back to the frozen name. This supersedes domain §§4A.1 and 32.1 for Activity names. No semantic revision, snapshot change or Series switch follows a display-only rename. The historical Field and option label rules above are separate. Product §3.6 extends historical fields on explicit authoring commit, independently of Step propagation. The user decides once per new default. Preserve every original executable snapshot, Plan and active configuration.

Day and Plan share row content and timing rules. The launcher and Library share typed membership, one pin order and launch capability rules. Only a committed running result returns to Today as active. A backdated Sequence starts at the requested effective instant and reconciles to command time without replaying past alerts. Use command time for Recent.

### Preview v16 historical edit boundary

The preview addenda to the database and domain specifications govern Activity display labels and
new historical fields. Existing snapshot-field ownership rules extend only to explicit
`activity_history_field_sets` grants. A supplemental snapshot is shared across a single commit's
eligible history and is never an executable configuration. Template changes, the reviewed defaults,
and version invalidation are atomic. Live and Plan snapshots remain frozen. A reconciled backdated
Sequence uses command time for creation and Recent, and logical event times for intervals and facts.
Only a currently running timer can offer notification permission on that launch.
For a backdated Sequence linked explicitly to a Plan, the logical end may predate the Plan itself.
The v16 schema aligns with the existing Sequence fulfillment and correction rules above. Command
time still governs update ordering. All Activity Plan chronology checks remain in effect.

### Explicit standalone reassignment and historical forms

A standalone reassignment with the exact saved start and end instants has no proposed interval to preflight. Preserve the recorded interval even when the preceding Activity ends exactly at this start, as happens after Switch. Compare resolved instants including milliseconds. A reassignment that also moves either boundary retains the ordinary advisory preflight and requires approval on a match. The inclusive database predicate above, ordinary correction, new entry, timeline validation, and version checks are unchanged.

Only explicit reassignment may replace the source, field schema and statistics series of a completed standalone execution. Check both the displayed execution version and selected template revision at commit. Reconstruct the reviewed immutable snapshot from the source, keep the execution comment even when empty, and detach its old supplemental field sets. All writes including the Recent use at command time are one transaction. An untimed fact cannot acquire a measured interval or lose the distinction between missing and zero duration. A group retains its derived span. An explicit change of the group’s own Activity uses the same choice and correction as an ordinary history item, with the derived timing rules of group creation. Never let the editor delete a group as an ordinary standalone fact or change its membership. Sequence step replacement continues to use its own occurrence and interval policy.

A fulfilled Plan retains its frozen configuration and the same completed execution. The v17 replacement link records the explicit exception to snapshot equivalence. Live linkage, initial fulfillment, ordinary correction and all ownership checks remain strict. Keep that association when correcting the replacement comment. A different source name alone never establishes identity.

Reading or browsing a catalog is side-effect-free. Choosing an Activity for a new Step uses the same catalog with bounded main-value metadata. A library choice inserts into the template draft or invokes the existing live insertion command for the selected position. Cancel returns to the calling form. A confirmed selection replaces only the appropriate draft, preserving dates, typed time and execution comments. Dirty state is based on current input compared to initial facts, including invalid edits. Restore the original values without leaving save/discard actions visible. A delete action must never discard a working draft.

### History value and catalog projections

A single bounded Recent query supplies both launch catalogs and all selection contexts. Select the latest 12 before filtering by permitted kind. Keep all folder and pin memberships. Keyset cursors identify an object by kind and ID. A recent item can have a second visible placement among pins. Search and continuation count it only once. Creating an Activity for manual history or a group stages the definition, actual fields and a save-to-library choice. Only confirmation materializes a template when requested. Otherwise the fact uses its own snapshot and the one-off series.

Room 18 adds an optional history presentation field ID to ActivityTemplate user state. Resolve it by stable field identity, with the recorded main field as the default mode. A source choice with a missing actual value has no fallback. Read page projections in bounded batches. A commented or renamed execution keeps the same source choice. Changing the display field alone has no semantic revision or snapshot cost.
