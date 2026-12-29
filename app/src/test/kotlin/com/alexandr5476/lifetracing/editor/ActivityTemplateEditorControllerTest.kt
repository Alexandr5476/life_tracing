@file:Suppress("LargeClass")

package com.alexandr5476.lifetracing.editor

import com.alexandr5476.lifetracing.domain.ActivityCategoryOptionDraft
import com.alexandr5476.lifetracing.domain.ActivityFieldDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplate
import com.alexandr5476.lifetracing.domain.ActivityTemplateDraft
import com.alexandr5476.lifetracing.domain.ActivityTemplateField
import com.alexandr5476.lifetracing.domain.ActivityTemplateFieldId
import com.alexandr5476.lifetracing.domain.ActivityTemplateId
import com.alexandr5476.lifetracing.domain.CustomFieldType
import com.alexandr5476.lifetracing.domain.DraftIdentity
import com.alexandr5476.lifetracing.domain.HistoricalFieldChoiceRequired
import com.alexandr5476.lifetracing.domain.HistoricalFieldDecision
import com.alexandr5476.lifetracing.domain.HistoricalFieldReview
import com.alexandr5476.lifetracing.domain.TemplateLibraryPlacement
import com.alexandr5476.lifetracing.domain.TimeTrackingMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class ActivityTemplateEditorControllerTest {
    @Test
    fun repeatedSaveDuringOneCreateCommitsExactlyOnce() =
        runBlocking {
            val releaseWrite = CompletableDeferred<Unit>()
            var writes = 0
            val controller =
                controller(
                    target = ActivityTemplateEditorTarget.New,
                    create = { draft, _, _ ->
                        writes++
                        releaseWrite.await()
                        template(draft)
                    },
                )
            controller.awaitReady()
            controller.updateDraft { it.copy(name = "Walk") }

            controller.save()
            controller.save()
            releaseWrite.complete(Unit)
            controller.awaitCommitted()

            assertEquals(1, writes)
            controller.close()
        }

    @Test
    fun dirtyBackRequiresDiscardButCleanBackDoesNot() =
        runBlocking {
            val controller = controller()
            controller.awaitReady()
            var exits = 0

            controller.requestBack { exits++ }
            assertEquals(1, exits)
            controller.updateDraft { it.copy(name = "Walk") }
            controller.requestBack { exits++ }

            assertTrue(controller.state.value.discardConfirmationVisible)
            controller.dismissDiscard()
            assertFalse(controller.state.value.discardConfirmationVisible)
            assertEquals("Walk", requireNotNull(controller.state.value.readyDraft()).name)
            controller.close()
        }

    @Test
    fun confirmedDiscardExitsWithoutWriting() =
        runBlocking {
            var exits = 0
            var writes = 0
            val controller =
                controller(create = { draft, _, _ ->
                    writes++
                    template(draft)
                })
            controller.awaitReady()
            controller.updateDraft { it.copy(name = "Walk") }

            controller.requestBack { exits++ }
            controller.discard { exits++ }

            assertEquals(1, exits)
            assertEquals(0, writes)
            controller.close()
        }

    @Test
    fun everyExitEntryPointWaitsForAnInFlightSaveInsteadOfReportingDiscard() =
        runBlocking {
            val writeStarted = CompletableDeferred<Unit>()
            val releaseWrite = CompletableDeferred<Unit>()
            var exits = 0
            var writes = 0
            val controller =
                controller(
                    create = { draft, _, _ ->
                        writes++
                        writeStarted.complete(Unit)
                        releaseWrite.await()
                        template(draft)
                    },
                )
            controller.awaitReady()
            controller.updateDraft { it.copy(name = "Walk") }
            controller.save()
            writeStarted.await()

            controller.requestBack { exits++ }
            controller.requestBack { exits++ }
            controller.discard { exits++ }

            assertEquals(0, exits)
            assertFalse(controller.state.value.discardConfirmationVisible)
            assertEquals(ActivityTemplateEditorSave.Saving, controller.state.value.save)
            releaseWrite.complete(Unit)
            controller.awaitCommitted()
            assertEquals(1, writes)
            controller.close()
        }

    @Test
    fun disposalNeverTurnsADraftIntoAWriteOrStartsASecondWriter() =
        runBlocking {
            val writeStarted = CompletableDeferred<Unit>()
            val releaseWrite = CompletableDeferred<Unit>()
            val writeFinished = CompletableDeferred<Unit>()
            var writes = 0
            val unsaved =
                controller(create = { draft, _, _ ->
                    writes++
                    template(draft)
                })
            unsaved.awaitReady()
            unsaved.updateDraft { it.copy(name = "Unsaved") }
            unsaved.close()
            assertEquals(0, writes)

            val saving =
                controller(
                    create = { draft, _, _ ->
                        writes++
                        writeStarted.complete(Unit)
                        releaseWrite.await()
                        writeFinished.complete(Unit)
                        template(draft)
                    },
                )
            saving.awaitReady()
            saving.updateDraft { it.copy(name = "Saving") }
            saving.save()
            writeStarted.await()
            saving.close()
            saving.save()
            releaseWrite.complete(Unit)
            writeFinished.await()
            saving.save()

            assertEquals(1, writes)
            assertFalse(saving.state.value.save is ActivityTemplateEditorSave.Committed)
        }

    @Test
    fun failedSaveKeepsTheDraftAndCanRetry() =
        runBlocking {
            var writes = 0
            val controller =
                controller(
                    create = { draft, _, _ ->
                        writes++
                        if (writes == 1) error("disk full")
                        template(draft)
                    },
                )
            controller.awaitReady()
            controller.updateDraft { it.copy(name = "Walk") }

            controller.save()
            controller.awaitSaveFailure()
            assertEquals(
                "Walk",
                controller.state.value
                    .readyDraft()
                    ?.name,
            )
            controller.save()
            controller.awaitCommitted()

            assertEquals(2, writes)
            controller.close()
        }

    @Test
    @Suppress("LongMethod") // The gate, failure, and retry assertions describe one save boundary.
    fun numberPresentationCannotDivergeFromTheFrozenRetryDraftWhileSaving() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val submitted = mutableListOf<ActivityTemplateDraft>()
            var writes = 0
            val controller =
                controller(
                    create = { draft, _, _ ->
                        submitted += draft
                        writes++
                        if (writes == 1) {
                            started.complete(Unit)
                            release.await()
                            error("disk full")
                        }
                        template(draft)
                    },
                )
            controller.awaitReady()
            controller.updateDraft {
                it.copy(
                    fields =
                        listOf(
                            numberField().let { field ->
                                ActivityFieldDraft(
                                    DraftIdentity.New("distance"),
                                    field.position,
                                    field.name,
                                    field.type,
                                    field.unit,
                                    field.displayPrecision,
                                    field.defaultNumberScaled,
                                    isMainValue = field.isMainValue,
                                )
                            },
                        ),
                )
            }
            val field =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            controller.save()
            started.await()
            controller.setNumberDefault(field, "2")
            controller.setDisplayPrecision(field, "2")
            release.complete(Unit)
            controller.awaitSaveFailure()

            val retryable =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            assertEquals(1_000, retryable.defaultNumberScaled)
            assertEquals(3, retryable.displayPrecision)
            assertTrue(
                controller.state.value.numberInputs
                    .isEmpty(),
            )
            controller.save()
            controller.awaitCommitted()
            assertEquals(submitted.first(), submitted.last())
            controller.close()
        }

    @Test
    fun staleRevisionKeepsDraftUntilExplicitReload() =
        runBlocking {
            var canonical = template(ActivityTemplateDraft("Original", null, TimeTrackingMode.STOPWATCH, null))
            val controller =
                existingController(
                    load = { canonical },
                    save = { _, expectedRevision, draft, _ ->
                        require(expectedRevision == canonical.revision) {
                            "ActivityTemplate revision changed concurrently"
                        }
                        template(draft)
                    },
                )
            controller.awaitReady()
            controller.updateDraft { it.copy(name = "My draft") }
            canonical = canonical.copy(name = "Elsewhere", revision = 2)

            controller.save()
            val failure = controller.awaitSaveFailure()
            assertTrue(failure.isConflict)
            assertEquals(
                "My draft",
                controller.state.value
                    .readyDraft()
                    ?.name,
            )

            controller.retry()
            controller.awaitReady { it.draft.name == "Elsewhere" }
            assertEquals(
                "Elsewhere",
                controller.state.value
                    .readyDraft()
                    ?.name,
            )
            controller.close()
        }

    @Test
    fun numericInputFollowsStableFieldLineageAndRemovalDropsStaleValidation() =
        runBlocking {
            val originalField = numberField()
            val original = templateWithField(originalField)
            var writes = 0
            val controller =
                existingController(
                    load = { original },
                    save = { _, _, draft, _ ->
                        writes++
                        template(draft)
                    },
                )
            controller.awaitReady()
            var field =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()

            controller.setNumberDefault(field, "invalid")
            val oldKey = field.identity.editorKey()
            assertFalse(
                controller.state.value.numberInputs
                    .getValue(oldKey)
                    .isValid,
            )

            controller.updateDraft { draft ->
                draft.copy(fields = listOf(draft.fields.single().copy(unit = "m")))
            }
            field =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            assertInstanceOf(DraftIdentity.Existing::class.java, field.identity)
            assertEquals(
                mapOf(oldKey to "invalid"),
                controller.state.value.numberInputs
                    .mapValues { it.value.text },
            )
            assertFalse(controller.state.value.inputsValid)

            controller.updateDraft { it.copy(fields = emptyList()) }
            assertTrue(
                controller.state.value.numberInputs
                    .isEmpty(),
            )
            assertTrue(
                controller.state.value.inputsValid,
            )
            controller.save()
            controller.awaitCommitted()
            assertEquals(1, writes)
            controller.close()
        }

    @Test
    @Suppress("LongMethod")
    fun finalUnitAndTypeReplacementUseNewSubmittedIdentity() =
        runBlocking {
            var unitSubmission: ActivityTemplateDraft? = null
            val controller =
                existingController(
                    load = { templateWithField(numberField()) },
                    save = { _, _, draft, _ ->
                        unitSubmission = draft
                        template(draft)
                    },
                )
            controller.awaitReady()
            val original =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            controller.setNumberDefault(original, "1,234")

            controller.updateDraft { draft ->
                draft.copy(fields = listOf(draft.fields.single().copy(unit = "m")))
            }
            val unitReplacement =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            assertEquals(original.identity, unitReplacement.identity)
            assertEquals(1_234, unitReplacement.defaultNumberScaled)
            assertEquals(
                mapOf(unitReplacement.identity.editorKey() to "1,234"),
                controller.state.value.numberInputs
                    .mapValues { it.value.text },
            )
            controller.save()
            controller.awaitCommitted()
            assertInstanceOf(DraftIdentity.New::class.java, unitSubmission!!.fields.single().identity)

            var typeSubmission: ActivityTemplateDraft? = null
            val typeController =
                existingController(
                    load = { templateWithField(numberField()) },
                    save = { _, _, draft, _ ->
                        typeSubmission = draft
                        template(draft)
                    },
                )
            typeController.awaitReady()
            val existingIdentity =
                typeController.state.value
                    .readyDraft()!!
                    .fields
                    .single()
                    .identity
            typeController.updateDraft { draft ->
                draft.copy(fields = listOf(draft.fields.single().copy(type = CustomFieldType.TEXT)))
            }
            val typeReplacement =
                typeController.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            assertEquals(existingIdentity, typeReplacement.identity)
            assertTrue(
                typeController.state.value.numberInputs
                    .isEmpty(),
            )
            assertTrue(
                typeController.state.value.inputsValid,
            )
            typeController.save()
            typeController.awaitCommitted()
            assertInstanceOf(DraftIdentity.New::class.java, typeSubmission!!.fields.single().identity)
            controller.close()
            typeController.close()
        }

    @Test
    fun anEmbeddedConsumerCannotAcceptAnUnnamedDraftEvenThroughARetainedAction() =
        runBlocking {
            val editor = controller(create = { _, _, _ -> error("A preview must not save the template") })
            editor.awaitReady()
            val accepted = mutableListOf<String>()
            val submit = { editor.submit { accepted += it.name } }
            submit()
            editor.updateDraft { it.copy(name = "Walk") }
            submit()
            editor.updateDraft { it.copy(name = "  ") }
            submit()
            assertEquals(listOf("Walk"), accepted)
            editor.close()
        }

    @Test
    fun rejectedInvalidPrecisionBlocksSaveAndLaunchUntilCorrected() =
        runBlocking {
            var writes = 0
            val controller =
                existingController(
                    load = { templateWithField(numberField().copy(displayPrecision = 2)) },
                    save = { _, _, draft, _ ->
                        writes++
                        template(draft)
                    },
                )
            controller.awaitReady()
            val original = controller.state.value.readyDraft()!!
            val field = original.fields.single()
            var launches = 0
            controller.setDisplayPrecision(field, "9")
            assertEquals(original, controller.state.value.readyDraft())
            controller.submit { launches++ }
            assertEquals(0, launches)
            controller.requestBack { error("Discard a rejected literal only after confirmation") }
            assertTrue(controller.state.value.discardConfirmationVisible)
            controller.dismissDiscard()

            controller.setNumberDefault(field, "0")
            controller.save()
            assertEquals(ActivityTemplateEditorSave.Idle, controller.state.value.save)
            assertEquals(0, writes)
            controller.setDisplayPrecision(field, "1")
            controller.submit {
                assertEquals(0L, it.fields.single().defaultNumberScaled)
                assertEquals(1, it.fields.single().displayPrecision)
                launches++
            }
            assertEquals(1, launches)
            controller.save()
            controller.awaitCommitted()
            assertEquals(1, writes)
            controller.close()
        }

    @Test
    @Suppress("LongMethod")
    fun precisionRevalidatesVisibleTextWithoutFallingBackToStoredDefault() =
        runBlocking {
            var writes = 0
            val controller =
                existingController(
                    load = { templateWithField(numberField().copy(displayPrecision = 2)) },
                    save = { _, _, draft, _ ->
                        writes++
                        template(draft)
                    },
                )
            controller.awaitReady()
            var field =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()

            controller.setNumberDefault(field, "1,234")
            assertFalse(
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .isValid,
            )
            controller.setDisplayPrecision(field, "0")

            assertEquals(
                "1,234",
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .text,
            )
            assertFalse(
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .isValid,
            )
            assertEquals(
                1_000,
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
                    .defaultNumberScaled,
            )
            controller.save()
            assertEquals(0, writes)

            field =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            controller.setDisplayPrecision(field, "3")
            assertEquals(
                "1,234",
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .text,
            )
            assertTrue(
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .isValid,
            )
            assertEquals(
                1_234,
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
                    .defaultNumberScaled,
            )

            field =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            controller.setNumberDefault(field, "")
            controller.setDisplayPrecision(field, "0")
            assertEquals(
                "",
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .text,
            )
            assertTrue(
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .isValid,
            )
            assertEquals(
                null,
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
                    .defaultNumberScaled,
            )

            field =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            controller.setNumberDefault(field, "1.2345")
            controller.setDisplayPrecision(field, "3")
            assertEquals(
                "1.2345",
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .text,
            )
            assertFalse(
                controller.state.value.numberInputs
                    .getValue(field.identity.editorKey())
                    .isValid,
            )
            controller.close()
        }

    @Test
    fun restoredFinalUnitAndTypeRetainExistingIdentityAtSubmission() =
        runBlocking {
            val submissions = mutableListOf<ActivityTemplateDraft>()
            val controller =
                existingController(
                    load = { templateWithField(numberField()) },
                    save = { _, _, draft, _ ->
                        submissions += draft
                        template(draft)
                    },
                )
            controller.awaitReady()
            val original =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()

            controller.updateDraft { draft -> draft.copy(fields = listOf(draft.fields.single().copy(unit = "m"))) }
            controller.updateDraft { draft -> draft.copy(fields = listOf(draft.fields.single().copy(unit = "km"))) }
            controller.updateDraft { draft ->
                draft.copy(fields = listOf(draft.fields.single().copy(type = CustomFieldType.TEXT)))
            }
            controller.updateDraft { draft ->
                draft.copy(
                    fields =
                        listOf(
                            draft.fields.single().copy(
                                type = CustomFieldType.NUMBER,
                                unit = "km",
                                displayPrecision = original.displayPrecision,
                                defaultNumberScaled = original.defaultNumberScaled,
                                isMainValue = original.isMainValue,
                            ),
                        ),
                )
            }
            controller.save()
            controller.awaitCommitted()

            assertEquals(
                original.identity,
                submissions
                    .single()
                    .fields
                    .single()
                    .identity,
            )
            controller.close()
        }

    @Test
    fun compatibleExistingFieldEditKeepsIdentity() =
        runBlocking {
            val controller = existingController(load = { templateWithField(numberField()) })
            controller.awaitReady()
            val existingIdentity =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
                    .identity

            controller.updateDraft { draft ->
                draft.copy(fields = listOf(draft.fields.single().copy(name = "Length", displayPrecision = 2)))
            }

            assertEquals(
                existingIdentity,
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
                    .identity,
            )
            controller.close()
        }

    @Test
    fun switchingAwayFromTimerClearsTheTargetWithoutWriting() =
        runBlocking {
            var writes = 0
            val controller =
                controller(
                    create = { draft, _, _ ->
                        writes++
                        template(draft)
                    },
                )
            controller.awaitReady()

            controller.setTimeTrackingMode(TimeTrackingMode.TIMER)
            controller.setTimerTargetSeconds("125")
            controller.setTimeTrackingMode(TimeTrackingMode.NO_LIVE_TRACKING)

            val draft = requireNotNull(controller.state.value.readyDraft())
            assertEquals(TimeTrackingMode.NO_LIVE_TRACKING, draft.timeTrackingMode)
            assertEquals(null, draft.timerTarget)
            assertEquals(0, writes)
            controller.close()
        }

    @Test
    fun obsoleteRetryCannotReplaceANewerAcceptedDraft() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            var reads = 0
            val controller =
                existingController(load = {
                    if (++reads == 1) {
                        started.complete(Unit)
                        release.await()
                        finished.complete(Unit)
                        error("obsolete read")
                    }
                    template(ActivityTemplateDraft("Current", null, TimeTrackingMode.STOPWATCH, null))
                })
            started.await()
            controller.retry()
            controller.awaitReady()
            controller.updateDraft { it.copy(name = "Unsaved current draft") }
            release.complete(Unit)
            finished.await()
            kotlinx.coroutines.yield()
            assertEquals(
                "Unsaved current draft",
                controller.state.value
                    .readyDraft()
                    ?.name,
            )
            controller.close()
        }

    @Test
    fun removedNumberCallbacksCannotPoisonSurvivingDraftOrUseCapturedPrecision() =
        runBlocking {
            val controller = existingController(load = { templateWithField(numberField()) })
            controller.awaitReady()
            val captured =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            controller.setDisplayPrecision(captured, "1")
            controller.setNumberDefault(captured, "1.23")
            assertFalse(
                controller.state.value.numberInputs
                    .getValue(captured.identity.editorKey())
                    .isValid,
            )
            controller.updateDraft { it.copy(fields = emptyList()) }
            val before = controller.state.value
            controller.setNumberDefault(captured, "invalid")
            controller.setDisplayPrecision(captured, "2")
            assertEquals(before, controller.state.value)
            controller.close()
        }

    @Test
    fun dismissedDiscardAndClosedRouteCallbacksCannotExit() =
        runBlocking {
            val controller = controller()
            controller.awaitReady()
            controller.updateDraft { it.copy(name = "Unsaved") }
            controller.requestBack { error("Dirty draft exited") }
            controller.dismissDiscard()
            var exits = 0
            controller.discard { exits++ }
            assertEquals(0, exits)
            controller.close()
            controller.requestBack { exits++ }
            assertEquals(0, exits)
        }

    @Test
    fun presentationLeasesRejectRemovedTypedFieldsObsoleteLoadsAndDisposedActions() =
        runBlocking {
            val controller = existingController(load = { templateWithField(numberField()) })
            controller.awaitReady()
            val field =
                controller.state.value
                    .readyDraft()!!
                    .fields
                    .single()
            val actions = ActivityTemplateEditorActions(controller, controller.state.value.generation)
            controller.updateDraft { it.copy(fields = listOf(field.copy(type = CustomFieldType.TEXT))) }
            val changedType = controller.state.value
            actions.field(field) { it.copy(name = "Stale Number control") }
            assertEquals(changedType, controller.state.value)
            controller.updateDraft { it.copy(fields = emptyList()) }
            val removed = controller.state.value
            actions.field(field) { it.copy(name = "Wrong field") }
            assertEquals(removed, controller.state.value)
            controller.retry()
            controller.awaitReady()
            val reloaded = controller.state.value
            actions.update { it.copy(name = "Obsolete draft") }
            assertEquals(reloaded, controller.state.value)
            val attached = ActivityTemplateEditorActions(controller, controller.state.value.generation)
            attached.attached = false
            attached.invoke(controller::save)
            assertEquals(reloaded, controller.state.value)
            controller.close()
        }

    @Test
    fun timerInvalidInputCannotCommitAndInvalidPristinePersistedTimerRequiresDiscard() =
        runBlocking {
            var writes = 0
            val original =
                template(ActivityTemplateDraft("Invalid persisted timer", null, TimeTrackingMode.TIMER, null))
            val controller =
                existingController(load = { original }, save = {
                    _,
                    _,
                    draft,
                    _,
                    ->
                    writes++
                    template(draft)
                })
            controller.awaitReady()
            for (text in listOf("", "0", "-1", "bad", "9223372036854775808")) {
                controller.setTimerTargetSeconds(text)
                controller.save()
                assertTrue(controller.state.value.timerTargetError)
                assertNull(
                    controller.state.value
                        .readyDraft()!!
                        .timerTarget,
                )
                assertEquals(0, writes)
            }
            controller.requestBack { error("Invalid Timer input was discarded") }
            assertTrue(controller.state.value.discardConfirmationVisible)
            controller.dismissDiscard()
            controller.setTimerTargetSeconds("90")
            controller.save()
            controller.awaitCommitted()
            assertEquals(1, writes)
            controller.close()
        }

    @Test
    fun obsoleteSuccessfulLoadAndClosedRouteCannotPublishReady() =
        runBlocking {
            for (close in listOf(false, true)) {
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                val completed = CompletableDeferred<Unit>()
                var reads = 0
                val controller =
                    existingController(load = {
                        if (++reads == 1) {
                            entered.complete(Unit)
                            release.await()
                            completed.complete(Unit)
                            template(ActivityTemplateDraft("Obsolete", null, TimeTrackingMode.STOPWATCH, null))
                        } else {
                            template(ActivityTemplateDraft("Accepted", null, TimeTrackingMode.STOPWATCH, null))
                        }
                    })
                entered.await()
                if (close) {
                    controller.close()
                } else {
                    controller.retry()
                    controller.awaitReady()
                    controller.updateDraft { it.copy(name = "Accepted unsaved") }
                }
                val before = controller.state.value
                release.complete(Unit)
                completed.await()
                kotlinx.coroutines.yield()
                assertEquals(before, controller.state.value)
                controller.close()
            }
        }

    @Test
    fun fieldReviewFreezesReplacementIdentitiesAndRejectsDismissedCallbacks() =
        runBlocking {
            val original = templateWithField(numberField())
            val saves = mutableListOf<ActivityTemplateDraft>()
            val controller =
                existingController(
                    load = { original },
                    save = { id, rev, draft, _ ->
                        val review = HistoricalFieldReview(id, rev, original.name, draft.fields, 2, "history")
                        if (draft.historyDecision?.review != review) throw HistoricalFieldChoiceRequired(review)
                        saves += draft
                        original
                    },
                )
            controller.awaitReady()
            controller.updateDraft { it.copy(fields = listOf(it.fields.single().copy(unit = "m"))) }

            suspend fun review(): HistoricalFieldReview {
                controller.save()
                return withTimeout(
                    2_000,
                ) { requireNotNull(controller.state.first { it.historyReview != null }.historyReview) }
            }

            fun choice(review: HistoricalFieldReview) =
                HistoricalFieldDecision(
                    review,
                    mapOf((review.defaults.single().identity as DraftIdentity.New).key to false),
                )
            val cancelled = review()
            controller.updateDraft { it.copy(name = "Stale edit") }
            controller.resolveHistory(cancelled, null)
            assertTrue(saves.isEmpty())
            assertEquals(
                original.name,
                controller.state.value
                    .readyDraft()
                    ?.name,
            )
            val confirmed = review()
            controller.resolveHistory(cancelled, choice(cancelled))
            assertTrue(saves.isEmpty())
            assertThrows(IllegalArgumentException::class.java) { HistoricalFieldDecision(confirmed, emptyMap()) }
            controller.resolveHistory(confirmed, choice(confirmed))
            controller.resolveHistory(confirmed, choice(confirmed))
            controller.awaitCommitted()
            assertEquals(confirmed.addedFields, saves.single().fields)
            assertEquals(choice(confirmed), saves.single().historyDecision)
        }

    @Test
    fun historyReviewShowsZeroUnitTextAndTheCategoryChosenByIdentity() {
        val number = ActivityFieldDraft(DraftIdentity.New("amount"), 0, "Distance", CustomFieldType.NUMBER, "m", 2, 0L)
        val text =
            ActivityFieldDraft(DraftIdentity.New("text"), 1, "When", CustomFieldType.TEXT, defaultText = "Morning")
        val category =
            ActivityFieldDraft(
                DraftIdentity.New("cat"),
                2,
                "Place",
                CustomFieldType.CATEGORY,
                defaultCategoryOption = DraftIdentity.New("trip"),
                categoryOptions =
                    listOf(
                        ActivityCategoryOptionDraft(DraftIdentity.New("home"), 0, "Home"),
                        ActivityCategoryOptionDraft(DraftIdentity.New("trip"), 1, "Out"),
                    ),
            )
        assertEquals("0 m", number.historicalDefaultLabel())
        assertEquals("7.123 m", number.copy(defaultNumberScaled = 7_123).historicalDefaultLabel())
        assertEquals("Morning", text.historicalDefaultLabel())
        assertEquals("Out", category.historicalDefaultLabel())
    }

    private fun CoroutineScope.controller(
        target: ActivityTemplateEditorTarget = ActivityTemplateEditorTarget.New,
        create: suspend (
            ActivityTemplateDraft,
            TemplateLibraryPlacement,
            Instant,
        ) -> ActivityTemplate = { draft, _, _ ->
            template(draft)
        },
    ): ActivityTemplateEditorController =
        ActivityTemplateEditorController(
            this,
            target,
            { null },
            create,
            { _, _, draft, _ -> template(draft) },
            { Instant.EPOCH },
        )

    private fun CoroutineScope.existingController(
        load: suspend (ActivityTemplateId) -> ActivityTemplate?,
        save: suspend (ActivityTemplateId, Long, ActivityTemplateDraft, Instant) -> ActivityTemplate =
            { _, _, draft, _ -> template(draft) },
    ) = ActivityTemplateEditorController(
        this,
        ActivityTemplateEditorTarget.Existing(ActivityTemplateId("template")),
        load,
        { draft, _, _ -> template(draft) },
        save,
        { Instant.EPOCH },
    )

    private suspend fun ActivityTemplateEditorController.awaitReady(
        predicate: (ActivityTemplateEditorLoad.Ready) -> Boolean = {
            true
        },
    ) = withTimeout(2_000) {
        state.first { (it.load as? ActivityTemplateEditorLoad.Ready)?.let(predicate) == true }
    }

    private suspend fun ActivityTemplateEditorController.awaitSaveFailure() =
        withTimeout(2_000) {
            state.first { it.save is ActivityTemplateEditorSave.Failure }.save as ActivityTemplateEditorSave.Failure
        }

    private suspend fun ActivityTemplateEditorController.awaitCommitted() =
        withTimeout(2_000) { state.first { it.save is ActivityTemplateEditorSave.Committed } }

    private fun template(draft: ActivityTemplateDraft) =
        ActivityTemplate(
            ActivityTemplateId("template"),
            draft.name,
            draft.shortComment,
            draft.timeTrackingMode,
            draft.timerTarget,
            com.alexandr5476.lifetracing.domain
                .StatisticsSeriesId("series"),
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
            settings = draft.settings,
        )

    private fun templateWithField(field: ActivityTemplateField) =
        template(ActivityTemplateDraft("Walk", null, TimeTrackingMode.STOPWATCH, null)).copy(fields = listOf(field))

    private fun numberField() =
        ActivityTemplateField(
            ActivityTemplateFieldId("distance"),
            0,
            "Distance",
            CustomFieldType.NUMBER,
            "km",
            3,
            1_000,
            isMainValue = true,
            createdAt = Instant.EPOCH,
            updatedAt = Instant.EPOCH,
        )
}
