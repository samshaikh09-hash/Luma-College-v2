package io.github.impostor343.luma.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CalendarEventEntity::class,
        ReminderRuleEntity::class,
        SemesterEntity::class,
        SubjectEntity::class,
        TimetableLectureEntity::class,
        AttendanceRecordEntity::class,
        AttendanceHistoryEntity::class,
        ResultSemesterEntity::class,
        ResultSubjectEntity::class,
        InternalMarksEntity::class,
        SubjectChapterEntity::class,
        ChapterMaterialEntity::class,
        SubjectQuestionEntity::class,
        RevisionSessionEntity::class,
        ExamPlanEntity::class,
        ExamPlanItemEntity::class,
        PredictedPaperEntity::class,
        ExamReviewQuestionEntity::class,
        ActualExamPaperEntity::class,
        ActualExamQuestionEntity::class
    ],
    version = 37,
    exportSchema = false
)
abstract class LumaDatabase : RoomDatabase() {
    abstract fun calendarEventDao(): CalendarEventDao
    abstract fun reminderRuleDao(): ReminderRuleDao
    abstract fun collegeDao(): CollegeDao
    abstract fun resultsDao(): ResultsDao
    abstract fun studyVaultDao(): StudyVaultDao
    abstract fun examPlanDao(): ExamPlanDao
    abstract fun examPaperDao(): ExamPaperDao
    abstract fun actualExamPaperDao(): ActualExamPaperDao

    companion object {
        @Volatile
        private var INSTANCE: LumaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `diary_entries` (
                        `id` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `timeMinutes` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `mood` TEXT NOT NULL,
                        `tagsCsv` TEXT NOT NULL,
                        `linkedCalendarEventId` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_diary_entries_dateIso` ON `diary_entries` (`dateIso`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `reminder_rules` ADD COLUMN `alarmMode` TEXT")
                db.execSQL("ALTER TABLE `reminder_rules` ADD COLUMN `alarmSoundUri` TEXT")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `alarms` (`id` TEXT NOT NULL, `hour` INTEGER NOT NULL, `minute` INTEGER NOT NULL, `label` TEXT NOT NULL, `enabled` INTEGER NOT NULL, `soundMode` TEXT NOT NULL, `soundUri` TEXT, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `alarm_outcomes` (`id` TEXT NOT NULL, `alarmId` TEXT NOT NULL, `dateIso` TEXT NOT NULL, `outcome` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `goodThings` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `badThings` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `diary_entries` ADD COLUMN `category` TEXT NOT NULL DEFAULT 'PERSONAL'")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `earlyFinishEnabled` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `result_semesters` (`id` TEXT NOT NULL, `yearNumber` INTEGER NOT NULL, `semesterNumber` INTEGER NOT NULL, `spi` REAL, `pdfUri` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_result_semesters_yearNumber_semesterNumber` ON `result_semesters` (`yearNumber`, `semesterNumber`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `result_subjects` (`id` TEXT NOT NULL, `resultSemesterId` TEXT NOT NULL, `name` TEXT NOT NULL, `credits` REAL NOT NULL, `grade` TEXT NOT NULL, `gradePoint` REAL NOT NULL, `passed` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_result_subjects_resultSemesterId` ON `result_subjects` (`resultSemesterId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `internal_marks` (`id` TEXT NOT NULL, `subjectId` TEXT NOT NULL, `mid1` REAL, `mid2` REAL, `manualAttendancePercent` REAL, `firstFourDaysAttended` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_internal_marks_subjectId` ON `internal_marks` (`subjectId`)")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `trackCompletion` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `isCompleted` INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Existing alarms repeated every day, so they keep repeating every day.
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `repeatDays` TEXT NOT NULL DEFAULT '1,2,3,4,5,6,7'")
            }
        }

        /** Adds the series table and the episode reference on reviews. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `series` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `coverText` TEXT NOT NULL, `seasonEpisodesCsv` TEXT NOT NULL, PRIMARY KEY(`id`))")
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `episodeRef` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Regular teaching/Holiday became Working day; Routines became Personal (Schedule group). */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE calendar_events SET category = 'WORKING_DAY' WHERE category = 'REGULAR_TEACHING_HOLIDAY'")
                db.execSQL("UPDATE calendar_events SET category = 'PERSONAL_TASK' WHERE category = 'ROUTINE'")
            }
        }

        /** Media reviews now use a 0..10 rating scale; convert existing 0..5 values without losing their meaning. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE reviews SET rating = rating * 2 WHERE category IN ('MOVIES', 'SERIES')")
            }
        }


        /** Give every legacy series a permanent six-digit numeric ID and link its existing episode reviews. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cursor = db.query("SELECT id, title FROM series")
                val allSeries = mutableListOf<Pair<String, String>>()
                cursor.use {
                    while (it.moveToNext()) allSeries += it.getString(0) to it.getString(1)
                }
                val random = java.security.SecureRandom()
                allSeries.forEach { (oldId, title) ->
                    val newId = if (oldId.matches(Regex("\\d{6}"))) oldId else {
                        var candidate: String
                        do {
                            candidate = (100000 + random.nextInt(900000)).toString()
                            val check = db.query("SELECT COUNT(*) FROM series WHERE id = ?", arrayOf(candidate))
                            val exists = check.use { it.moveToFirst() && it.getInt(0) > 0 }
                        } while (exists)
                        db.execSQL("UPDATE series SET id = ? WHERE id = ?", arrayOf(candidate, oldId))
                        candidate
                    }
                    // Also attach any legacy title-only episode rows to the permanent ID.
                    db.execSQL(
                        "UPDATE reviews SET episodeRef = ? || episodeRef WHERE category = 'SERIES' AND title = ? AND episodeRef NOT LIKE ?",
                        arrayOf(newId, title, "$newId%")
                    )
                }
            }
        }

        /** Adds read-only local table for Planned Bytewise Lectures synced via offline IPC. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bytewise_planned_lectures` (
                        `planItemId` TEXT NOT NULL,
                        `moduleId` TEXT NOT NULL,
                        `moduleName` TEXT NOT NULL,
                        `scheduledDate` TEXT NOT NULL,
                        `day` INTEGER NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `topicId` TEXT NOT NULL,
                        `topicName` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `phase` TEXT NOT NULL,
                        `estimatedTime` TEXT NOT NULL,
                        `dayFocus` TEXT NOT NULL,
                        `orderInDay` INTEGER NOT NULL,
                        `sessionsInDay` INTEGER NOT NULL,
                        `planReason` TEXT NOT NULL,
                        `planUpdatedAt` TEXT NOT NULL,
                        `sourceEpoch` TEXT NOT NULL,
                        `syncedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`planItemId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_planned_lectures_scheduledDate` ON `bytewise_planned_lectures` (`scheduledDate`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_planned_lectures_moduleId` ON `bytewise_planned_lectures` (`moduleId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_planned_lectures_day` ON `bytewise_planned_lectures` (`day`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_planned_lectures_sessionId` ON `bytewise_planned_lectures` (`sessionId`)")
            }
        }

        /** Adds interactive Bytewise session schedule links and two-way outbound sync queue. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bytewise_session_links` (
                        `planItemId` TEXT NOT NULL,
                        `calendarEventId` TEXT NOT NULL,
                        `day` INTEGER NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `scheduledDate` TEXT NOT NULL,
                        `startTimeMinutes` INTEGER NOT NULL,
                        `endTimeMinutes` INTEGER NOT NULL,
                        `durationLimitMinutes` INTEGER NOT NULL,
                        `remindBeforeMinutes` INTEGER NOT NULL,
                        `useNotification` INTEGER NOT NULL,
                        `useFlashStart` INTEGER NOT NULL,
                        `useFlashEnd` INTEGER NOT NULL,
                        `soundEnabled` INTEGER NOT NULL,
                        `vibrateEnabled` INTEGER NOT NULL,
                        `alarmMode` TEXT NOT NULL,
                        `alarmSoundUri` TEXT,
                        `snoozeMinutes` INTEGER NOT NULL,
                        `linkedReviewId` TEXT,
                        `userCustomizedTiming` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`planItemId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_session_links_calendarEventId` ON `bytewise_session_links` (`calendarEventId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_session_links_day` ON `bytewise_session_links` (`day`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_session_links_sessionId` ON `bytewise_session_links` (`sessionId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_session_links_scheduledDate` ON `bytewise_session_links` (`scheduledDate`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `bytewise_outbound_events` (
                        `eventId` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `day` INTEGER NOT NULL,
                        `sessionId` TEXT NOT NULL,
                        `planItemId` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `syncedToBytewise` INTEGER NOT NULL,
                        `syncedAt` INTEGER,
                        PRIMARY KEY(`eventId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_outbound_events_syncedToBytewise` ON `bytewise_outbound_events` (`syncedToBytewise`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_outbound_events_createdAt` ON `bytewise_outbound_events` (`createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bytewise_outbound_events_day` ON `bytewise_outbound_events` (`day`)")
            }
        }

        /** Adds standard alarm options (vibrate, snooze duration, gradual volume, skip next occurrence). */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `vibrate` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `snoozeMinutes` INTEGER NOT NULL DEFAULT 10")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `gradualVolume` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `skipUntilMillis` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds official semester credits, completion flag, and subject attempt tracking for GTU calculation rules. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `result_semesters` ADD COLUMN `officialCredits` REAL")
                db.execSQL("ALTER TABLE `result_semesters` ADD COLUMN `isResultComplete` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `result_subjects` ADD COLUMN `subjectCode` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `result_subjects` ADD COLUMN `attemptNumber` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `result_subjects` ADD COLUMN `attemptType` TEXT NOT NULL DEFAULT 'REGULAR'")
                db.execSQL("ALTER TABLE `result_subjects` ADD COLUMN `recordedAt` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds manual subject-wise attendance columns, Study Vault (chapters/materials/Q-bank/revision), and Personal Top Lists. */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subjects` ADD COLUMN `manualAttended` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `subjects` ADD COLUMN `manualAbsent` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `subjects` ADD COLUMN `manualOverride` INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `subject_chapters` (
                        `id` TEXT NOT NULL,
                        `subjectId` TEXT NOT NULL,
                        `chapterNumber` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `pdfUri` TEXT NOT NULL,
                        `pdfTitle` TEXT NOT NULL,
                        `isCompleted` INTEGER NOT NULL,
                        `isRevised` INTEGER NOT NULL,
                        `revisionCount` INTEGER NOT NULL,
                        `lastRevisedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subject_chapters_subjectId` ON `subject_chapters` (`subjectId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `chapter_materials` (
                        `id` TEXT NOT NULL,
                        `subjectId` TEXT NOT NULL,
                        `chapterId` TEXT,
                        `title` TEXT NOT NULL,
                        `materialType` TEXT NOT NULL,
                        `uri` TEXT NOT NULL,
                        `contentText` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapter_materials_subjectId` ON `chapter_materials` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_chapter_materials_chapterId` ON `chapter_materials` (`chapterId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `subject_questions` (
                        `id` TEXT NOT NULL,
                        `subjectId` TEXT NOT NULL,
                        `chapterId` TEXT,
                        `question` TEXT NOT NULL,
                        `answer` TEXT NOT NULL,
                        `difficulty` TEXT NOT NULL,
                        `isImportant` INTEGER NOT NULL,
                        `isRevised` INTEGER NOT NULL,
                        `tagsCsv` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subject_questions_subjectId` ON `subject_questions` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_subject_questions_chapterId` ON `subject_questions` (`chapterId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `revision_sessions` (
                        `id` TEXT NOT NULL,
                        `subjectId` TEXT,
                        `examEventId` TEXT,
                        `chapterId` TEXT,
                        `durationMinutes` INTEGER NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `completedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_revision_sessions_subjectId` ON `revision_sessions` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_revision_sessions_examEventId` ON `revision_sessions` (`examEventId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_revision_sessions_dateIso` ON `revision_sessions` (`dateIso`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `personal_top_lists` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `categoryScope` TEXT NOT NULL,
                        `moodTag` TEXT NOT NULL,
                        `accentHex` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `personal_top_list_items` (
                        `id` TEXT NOT NULL,
                        `listId` TEXT NOT NULL,
                        `rankOrder` INTEGER NOT NULL,
                        `itemType` TEXT NOT NULL,
                        `refId` TEXT,
                        `title` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `rating` REAL NOT NULL,
                        `coverUri` TEXT,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_personal_top_list_items_listId` ON `personal_top_list_items` (`listId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exam_plans` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `subjectId` TEXT,
                        `examDateIso` TEXT,
                        `timeLimitLabel` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_plans_subjectId` ON `exam_plans` (`subjectId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exam_plan_items` (
                        `id` TEXT NOT NULL,
                        `planId` TEXT NOT NULL,
                        `itemType` TEXT NOT NULL,
                        `subjectId` TEXT,
                        `chapterId` TEXT,
                        `title` TEXT NOT NULL,
                        `isChecked` INTEGER NOT NULL,
                        `tagsCsv` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_plan_items_planId` ON `exam_plan_items` (`planId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_plan_items_subjectId` ON `exam_plan_items` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_plan_items_chapterId` ON `exam_plan_items` (`chapterId`)")
            }
        }

        /** Adds subject initials, lecture floor & custom tag, and event custom tag. */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subjects` ADD COLUMN `initials` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `timetable_lectures` ADD COLUMN `floor` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `timetable_lectures` ADD COLUMN `tag` TEXT NOT NULL DEFAULT 'Lecture'")
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `customTag` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Adds priority and marks columns to subject_questions for chapter-wise Question Bank & AI import. */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subject_questions` ADD COLUMN `priority` TEXT NOT NULL DEFAULT 'Medium'")
                db.execSQL("ALTER TABLE `subject_questions` ADD COLUMN `marks` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Adds subject icon customization (iconKey, iconColorHex) and calendar event snoozeCount tracking. */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subjects` ADD COLUMN `iconKey` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `subjects` ADD COLUMN `iconColorHex` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `snoozeCount` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds Luma Media 2-way sync tables (tombstones, moments, score logs, meta) and LWW timestamps. */
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `series` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `series` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `personal_top_list_items` ADD COLUMN `subtitle` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `personal_top_list_items` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_sync_tombstones` (
                        `compositeKey` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `entityId` TEXT NOT NULL,
                        `deletedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`compositeKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_sync_tombstones_kind` ON `media_sync_tombstones` (`kind`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_sync_tombstones_deletedAt` ON `media_sync_tombstones` (`deletedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_favourite_moments` (
                        `id` TEXT NOT NULL,
                        `mediaId` TEXT NOT NULL,
                        `reviewId` TEXT,
                        `timestampMs` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        `durationAtSaveMs` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_favourite_moments_reviewId` ON `media_favourite_moments` (`reviewId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_favourite_moments_mediaId` ON `media_favourite_moments` (`mediaId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_watch_score_logs` (
                        `id` TEXT NOT NULL,
                        `reviewId` TEXT,
                        `mediaId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `startMinuteOfDay` INTEGER NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        `scoredMinutes` INTEGER NOT NULL,
                        `wasPlanned` INTEGER NOT NULL,
                        `matchedEventId` TEXT,
                        `pointsDelta` REAL NOT NULL,
                        `dailyScoreImpactPct` REAL NOT NULL,
                        `explanation` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_watch_score_logs_dateIso` ON `media_watch_score_logs` (`dateIso`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_watch_score_logs_matchedEventId` ON `media_watch_score_logs` (`matchedEventId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_watch_score_logs_reviewId` ON `media_watch_score_logs` (`reviewId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_sync_meta` (
                        `key` TEXT NOT NULL,
                        `value` TEXT NOT NULL,
                        PRIMARY KEY(`key`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `subject_questions` ADD COLUMN `co` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `examFormat` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `examMaxMarks` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `examPrintedMarks` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `examScoredMarks` REAL NOT NULL DEFAULT 0.0")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `predicted_papers` (
                        `id` TEXT NOT NULL,
                        `subjectId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `paperType` TEXT NOT NULL,
                        `totalPrintedMarks` INTEGER NOT NULL,
                        `maxScoreableMarks` INTEGER NOT NULL,
                        `priorityMode` TEXT NOT NULL DEFAULT '',
                        `coMappingJson` TEXT NOT NULL DEFAULT '',
                        `slotsJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_predicted_papers_subjectId` ON `predicted_papers` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_predicted_papers_updatedAt` ON `predicted_papers` (`updatedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `exam_review_questions` (
                        `id` TEXT NOT NULL,
                        `reviewId` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `sectionLabel` TEXT NOT NULL,
                        `questionNumber` INTEGER NOT NULL,
                        `subQuestion` TEXT NOT NULL,
                        `optionGroup` TEXT NOT NULL,
                        `optionBranch` INTEGER NOT NULL,
                        `questionText` TEXT NOT NULL,
                        `maxMarks` REAL NOT NULL,
                        `attempted` INTEGER NOT NULL,
                        `marksScored` REAL NOT NULL,
                        `performanceTag` TEXT NOT NULL,
                        `reviewNote` TEXT NOT NULL,
                        `co` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_review_questions_reviewId` ON `exam_review_questions` (`reviewId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_exam_review_questions_sortOrder` ON `exam_review_questions` (`sortOrder`)")
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Add explicit semesterId to predicted_papers and safely backfill from each subject's semester
                // without altering any existing predicted paper's subject or semester association.
                db.execSQL("ALTER TABLE `predicted_papers` ADD COLUMN `semesterId` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    UPDATE `predicted_papers`
                    SET `semesterId` = COALESCE(
                        (SELECT `semesterId` FROM `subjects` WHERE `subjects`.`id` = `predicted_papers`.`subjectId`),
                        ''
                    )
                    WHERE `semesterId` = ''
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_predicted_papers_semesterId` ON `predicted_papers` (`semesterId`)")

                // Dedicated Actual Exam Papers table (completely separated from Predicted Papers & Question Bank)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `actual_exam_papers` (
                        `id` TEXT NOT NULL,
                        `semesterId` TEXT NOT NULL,
                        `subjectId` TEXT NOT NULL,
                        `semesterNameSnapshot` TEXT NOT NULL,
                        `subjectNameSnapshot` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `examDateIso` TEXT NOT NULL,
                        `totalMarks` REAL NOT NULL,
                        `durationMinutes` INTEGER NOT NULL,
                        `examType` TEXT NOT NULL,
                        `instructions` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `sourceDocumentUri` TEXT NOT NULL,
                        `sourceDocumentName` TEXT NOT NULL,
                        `overallReviewed` INTEGER NOT NULL,
                        `overallExperience` TEXT NOT NULL,
                        `overallWhatWentWell` TEXT NOT NULL,
                        `overallWhatWentWrong` TEXT NOT NULL,
                        `confidentTopics` TEXT NOT NULL,
                        `struggledTopics` TEXT NOT NULL,
                        `timeManagementNote` TEXT NOT NULL,
                        `paperDifficulty` TEXT NOT NULL,
                        `mistakesMade` TEXT NOT NULL,
                        `improvementPlan` TEXT NOT NULL,
                        `overallPersonalNotes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_actual_exam_papers_semesterId` ON `actual_exam_papers` (`semesterId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_actual_exam_papers_subjectId` ON `actual_exam_papers` (`subjectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_actual_exam_papers_examDateIso` ON `actual_exam_papers` (`examDateIso`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_actual_exam_papers_updatedAt` ON `actual_exam_papers` (`updatedAt`)")

                // Dedicated Actual Exam Paper Questions table (immutable snapshots + individual question review)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `actual_exam_questions` (
                        `id` TEXT NOT NULL,
                        `paperId` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `sourceQuestionBankId` TEXT,
                        `sectionTitle` TEXT NOT NULL,
                        `questionNumber` TEXT NOT NULL,
                        `parentQuestionNumber` TEXT NOT NULL,
                        `subQuestionLabel` TEXT NOT NULL,
                        `questionText` TEXT NOT NULL,
                        `maxMarks` REAL NOT NULL,
                        `questionType` TEXT NOT NULL,
                        `topicOrUnit` TEXT NOT NULL,
                        `referenceAnswer` TEXT NOT NULL,
                        `imageUri` TEXT NOT NULL,
                        `needsCorrectionFlag` INTEGER NOT NULL,
                        `correctionNote` TEXT NOT NULL,
                        `isReviewed` INTEGER NOT NULL,
                        `attempted` INTEGER NOT NULL,
                        `marksObtained` REAL,
                        `correctness` TEXT NOT NULL,
                        `difficulty` TEXT NOT NULL,
                        `attemptedAnswer` TEXT NOT NULL,
                        `whatIDidWell` TEXT NOT NULL,
                        `whatIDidWrong` TEXT NOT NULL,
                        `whatToImprove` TEXT NOT NULL,
                        `personalNotes` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_actual_exam_questions_paperId` ON `actual_exam_questions` (`paperId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_actual_exam_questions_sortOrder` ON `actual_exam_questions` (`sortOrder`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_actual_exam_questions_sourceQuestionBankId` ON `actual_exam_questions` (`sourceQuestionBankId`)")
            }
        }

        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `exam_plans` ADD COLUMN `dailyStudyMinutes` INTEGER NOT NULL DEFAULT 120")
                db.execSQL("ALTER TABLE `exam_plans` ADD COLUMN `defaultStartMinute` INTEGER NOT NULL DEFAULT 1080")
                db.execSQL("ALTER TABLE `exam_plans` ADD COLUMN `syncToTasks` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `exam_plans` ADD COLUMN `startDateIso` TEXT")

                db.execSQL("ALTER TABLE `exam_plan_items` ADD COLUMN `scheduledDateIso` TEXT")
                db.execSQL("ALTER TABLE `exam_plan_items` ADD COLUMN `startTimeMinutes` INTEGER")
                db.execSQL("ALTER TABLE `exam_plan_items` ADD COLUMN `endTimeMinutes` INTEGER")
                db.execSQL("ALTER TABLE `exam_plan_items` ADD COLUMN `estimatedMinutes` INTEGER NOT NULL DEFAULT 60")
                db.execSQL("ALTER TABLE `exam_plan_items` ADD COLUMN `priority` TEXT NOT NULL DEFAULT 'MEDIUM'")
                db.execSQL("ALTER TABLE `exam_plan_items` ADD COLUMN `phase` TEXT NOT NULL DEFAULT 'STUDY'")
                db.execSQL("ALTER TABLE `exam_plan_items` ADD COLUMN `linkedCalendarEventId` TEXT")
            }
        }

        /** Adds optional episode-wise media metadata to calendar_events for Series blocks & Luma Media sync. */
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `mediaSeriesId` TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `mediaSeasonNumber` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `mediaEpisodeNumber` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `mediaEpisodeTitle` TEXT DEFAULT NULL")
            }
        }

        /** Adds advanced alarm customization columns + Universal Flash Interruption configs and logs. */
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `categoryId` TEXT NOT NULL DEFAULT 'WAKE_UP'")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `volume` REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `vibrationPattern` TEXT NOT NULL DEFAULT 'PULSE'")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `soundDurationSeconds` INTEGER NOT NULL DEFAULT 300")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `flashEnabled` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `maxSnoozeCount` INTEGER NOT NULL DEFAULT 3")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `requireDismissConfirm` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `alarms` ADD COLUMN `postAlarmAction` TEXT NOT NULL DEFAULT 'NONE'")

                db.execSQL("ALTER TABLE `alarm_outcomes` ADD COLUMN `snoozeCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `alarm_outcomes` ADD COLUMN `notes` TEXT NOT NULL DEFAULT ''")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `flash_interruption_configs` (
                        `targetKey` TEXT NOT NULL,
                        `targetType` TEXT NOT NULL,
                        `targetLabel` TEXT NOT NULL,
                        `enabled` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL DEFAULT 10,
                        `priority` TEXT NOT NULL DEFAULT 'NORMAL',
                        `flashEnabled` INTEGER NOT NULL DEFAULT 1,
                        `soundEnabled` INTEGER NOT NULL DEFAULT 1,
                        `readAloudEnabled` INTEGER NOT NULL DEFAULT 0,
                        `vibrateEnabled` INTEGER NOT NULL DEFAULT 1,
                        `visualNotificationEnabled` INTEGER NOT NULL DEFAULT 1,
                        `cooldownMinutes` INTEGER NOT NULL DEFAULT 1,
                        `allowDuringQuietHours` INTEGER NOT NULL DEFAULT 0,
                        `snoozeMinutes` INTEGER NOT NULL DEFAULT 5,
                        `updatedAt` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`targetKey`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `flash_interruption_logs` (
                        `id` TEXT NOT NULL,
                        `eventId` TEXT NOT NULL,
                        `targetKey` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `outcome` TEXT NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `elapsedSeconds` INTEGER NOT NULL,
                        `triggeredAt` INTEGER NOT NULL,
                        `respondedAt` INTEGER,
                        `dateIso` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_flash_interruption_logs_dateIso` ON `flash_interruption_logs` (`dateIso`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_flash_interruption_logs_triggeredAt` ON `flash_interruption_logs` (`triggeredAt`)")
            }
        }

        /** Adds private locked Gallery tables: categories, media, comments, stories, and highlights. */
        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gallery_categories` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `coverMediaId` TEXT,
                        `accentHex` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_categories_sortOrder` ON `gallery_categories` (`sortOrder`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gallery_media` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `caption` TEXT NOT NULL,
                        `mediaType` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `thumbnailPath` TEXT NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `fileSizeBytes` INTEGER NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `timeMinutes` INTEGER NOT NULL,
                        `categoryId` TEXT,
                        `isFavorite` INTEGER NOT NULL,
                        `showInDiary` INTEGER NOT NULL,
                        `linkedDiaryEntryId` TEXT,
                        `audioUri` TEXT,
                        `audioTitle` TEXT NOT NULL,
                        `audioIsBuiltIn` INTEGER NOT NULL,
                        `audioStartMs` INTEGER NOT NULL,
                        `audioDurationMs` INTEGER NOT NULL,
                        `editStateJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_media_dateIso` ON `gallery_media` (`dateIso`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_media_categoryId` ON `gallery_media` (`categoryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_media_linkedDiaryEntryId` ON `gallery_media` (`linkedDiaryEntryId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_media_createdAt` ON `gallery_media` (`createdAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gallery_comments` (
                        `id` TEXT NOT NULL,
                        `mediaId` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_comments_mediaId` ON `gallery_comments` (`mediaId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_comments_createdAt` ON `gallery_comments` (`createdAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gallery_stories` (
                        `id` TEXT NOT NULL,
                        `mediaId` TEXT,
                        `mediaType` TEXT NOT NULL,
                        `localFilePath` TEXT NOT NULL,
                        `caption` TEXT NOT NULL,
                        `audioUri` TEXT,
                        `audioTitle` TEXT NOT NULL,
                        `audioIsBuiltIn` INTEGER NOT NULL,
                        `audioStartMs` INTEGER NOT NULL,
                        `audioDurationMs` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `expiresAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_stories_expiresAt` ON `gallery_stories` (`expiresAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_stories_createdAt` ON `gallery_stories` (`createdAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gallery_highlights` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `coverStoryId` TEXT,
                        `coverPath` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_highlights_createdAt` ON `gallery_highlights` (`createdAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gallery_highlight_items` (
                        `id` TEXT NOT NULL,
                        `highlightId` TEXT NOT NULL,
                        `storyId` TEXT NOT NULL,
                        `sortOrder` INTEGER NOT NULL,
                        `addedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_highlight_items_highlightId` ON `gallery_highlight_items` (`highlightId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_gallery_highlight_items_storyId` ON `gallery_highlight_items` (`storyId`)")
            }
        }

        /** Upgrades gallery_stories with exact video duration, draggable Instagram-style music sticker, caption overlay, canvas background, fit mode, and video mute toggle. */
        val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `videoDurationMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `displayDurationMs` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `audioArtist` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `audioArtPath` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `musicStyle` TEXT NOT NULL DEFAULT 'GLASS_PILL'")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `musicX` REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `musicY` REAL NOT NULL DEFAULT 0.78")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `musicScale` REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `captionStyle` TEXT NOT NULL DEFAULT 'SOFT_BOX'")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `captionX` REAL NOT NULL DEFAULT 0.5")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `captionY` REAL NOT NULL DEFAULT 0.22")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `captionScale` REAL NOT NULL DEFAULT 1.0")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `captionColorHex` TEXT NOT NULL DEFAULT '#FFFFFF'")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `backgroundHex` TEXT NOT NULL DEFAULT '#0E100F'")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `fitMode` TEXT NOT NULL DEFAULT 'FIT'")
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `videoMuted` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds thumbnailPath to gallery_stories so video stories always render crisp ring and highlight covers. */
        val MIGRATION_30_31 = object : Migration(30, 31) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `gallery_stories` ADD COLUMN `thumbnailPath` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Adds actualStartTimeMinutes/actualEndTimeMinutes to calendar_events and status/isCurrentActive to bytewise_planned_lectures. */
        val MIGRATION_31_32 = object : Migration(31, 32) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `actualStartTimeMinutes` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `actualEndTimeMinutes` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `bytewise_planned_lectures` ADD COLUMN `status` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `bytewise_planned_lectures` ADD COLUMN `isCurrentActive` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Adds appsCsv to freestyle_logs and creates manual_screen_time_entries for single-source-of-truth Freestyle ↔ Screen Time sync. */
        val MIGRATION_32_33 = object : Migration(32, 33) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `freestyle_logs` ADD COLUMN `appsCsv` TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `manual_screen_time_entries` (
                        `id` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `minutes` INTEGER NOT NULL,
                        `notes` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_manual_screen_time_entries_dateIso` ON `manual_screen_time_entries` (`dateIso`)")
            }
        }

        /** Adds actualDurationMinutes and completionMode to calendar_events for optional actual time tracking and FULL vs PARTIAL early-finish scoring. */
        val MIGRATION_33_34 = object : Migration(33, 34) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `actualDurationMinutes` INTEGER DEFAULT NULL")
                db.execSQL("ALTER TABLE `calendar_events` ADD COLUMN `completionMode` TEXT NOT NULL DEFAULT 'FULL'")
            }
        }

        /** Adds coverText (custom poster initials) to reviews so movies and series entries can customize poster initials independently. */
        val MIGRATION_34_35 = object : Migration(34, 35) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `reviews` ADD COLUMN `coverText` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** Adds Living Yearbook tables: profile, immutable editions archive, time capsules, special events, and crash-safe birthday theme state. */
        val MIGRATION_35_36 = object : Migration(35, 36) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `yearbook_profile` (
                        `id` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `birthDateIso` TEXT NOT NULL,
                        `avatarUri` TEXT NOT NULL,
                        `pronouns` TEXT NOT NULL,
                        `timeZoneOverride` TEXT NOT NULL,
                        `aboutMe` TEXT NOT NULL,
                        `milestonesCsv` TEXT NOT NULL,
                        `autoWrapEnabled` INTEGER NOT NULL,
                        `autoPresentOnBirthday` INTEGER NOT NULL,
                        `periodMode` TEXT NOT NULL,
                        `decadeEditionsEnabled` INTEGER NOT NULL,
                        `longerMilestoneStyle` INTEGER NOT NULL,
                        `fullAppThemeEnabled` INTEGER NOT NULL,
                        `themeDurationMode` TEXT NOT NULL,
                        `themeIntensity` TEXT NOT NULL,
                        `birthdayNotificationEnabled` INTEGER NOT NULL,
                        `humourIntensity` TEXT NOT NULL,
                        `emotionalTone` TEXT NOT NULL,
                        `mascotAnimationIntensity` TEXT NOT NULL,
                        `hapticsEnabled` INTEGER NOT NULL,
                        `includeGallery` INTEGER NOT NULL,
                        `includeDiary` INTEGER NOT NULL,
                        `includeEntertainment` INTEGER NOT NULL,
                        `includeAcademics` INTEGER NOT NULL,
                        `includeComparisons` INTEGER NOT NULL,
                        `capsuleNotificationPrivacy` INTEGER NOT NULL,
                        `globalMisdirectionEnabled` INTEGER NOT NULL,
                        `dialogueHistoryJson` TEXT NOT NULL,
                        `lastOpenedDateIso` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `yearbook_editions` (
                        `id` TEXT NOT NULL,
                        `editionKey` TEXT NOT NULL,
                        `editionType` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `ageAtEdition` INTEGER,
                        `periodStartIso` TEXT NOT NULL,
                        `periodEndIso` TEXT NOT NULL,
                        `isPartialPeriod` INTEGER NOT NULL,
                        `triggerDateIso` TEXT NOT NULL,
                        `timeZoneId` TEXT NOT NULL,
                        `sourceEventId` TEXT,
                        `status` TEXT NOT NULL,
                        `currentSlideIndex` INTEGER NOT NULL,
                        `totalSlides` INTEGER NOT NULL,
                        `openingLocationId` TEXT NOT NULL,
                        `metricsSnapshotJson` TEXT NOT NULL,
                        `slidesJson` TEXT NOT NULL,
                        `deliveredCapsuleIdsCsv` TEXT NOT NULL,
                        `themePresetKey` TEXT NOT NULL,
                        `isSecretEndingUnlocked` INTEGER NOT NULL,
                        `calculationVersion` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `completedAt` INTEGER,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_yearbook_editions_editionKey` ON `yearbook_editions` (`editionKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_yearbook_editions_triggerDateIso` ON `yearbook_editions` (`triggerDateIso`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_yearbook_editions_editionType` ON `yearbook_editions` (`editionType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_yearbook_editions_status` ON `yearbook_editions` (`status`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `time_capsules` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `createdDateIso` TEXT NOT NULL,
                        `ageAtWriting` INTEGER,
                        `targetType` TEXT NOT NULL,
                        `targetAge` INTEGER,
                        `targetDateIso` TEXT,
                        `tagsCsv` TEXT NOT NULL,
                        `attachmentUrisJson` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `deliveredAt` INTEGER,
                        `deliveredEditionId` TEXT,
                        `replyBody` TEXT NOT NULL,
                        `replyDateIso` TEXT NOT NULL,
                        `repliedAt` INTEGER,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_time_capsules_status` ON `time_capsules` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_time_capsules_targetAge` ON `time_capsules` (`targetAge`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_time_capsules_targetDateIso` ON `time_capsules` (`targetDateIso`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `yearbook_special_events` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `dateIso` TEXT NOT NULL,
                        `timeMinutes` INTEGER,
                        `category` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `locationText` TEXT NOT NULL,
                        `photoUrisJson` TEXT NOT NULL,
                        `linkedGalleryIdsJson` TEXT NOT NULL,
                        `reminderEnabled` INTEGER NOT NULL,
                        `makeSpecialScene` INTEGER NOT NULL,
                        `yearlyRecurrence` INTEGER NOT NULL,
                        `dramaticMisdirection` INTEGER NOT NULL,
                        `eventMessage` TEXT NOT NULL,
                        `lastPresentedYear` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_yearbook_special_events_dateIso` ON `yearbook_special_events` (`dateIso`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `yearbook_theme_state` (
                        `id` TEXT NOT NULL,
                        `isActive` INTEGER NOT NULL,
                        `editionId` TEXT,
                        `activeDateIso` TEXT NOT NULL,
                        `themePresetKey` TEXT NOT NULL,
                        `intensity` TEXT NOT NULL,
                        `expiresAtMillis` INTEGER NOT NULL,
                        `savedOriginalThemeMode` TEXT NOT NULL,
                        `savedOriginalAccent` TEXT NOT NULL,
                        `savedOriginalColorMix` TEXT NOT NULL,
                        `activatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** Drops unused non-College tables on upgrade while preserving 100% of College data. */
        val MIGRATION_36_37 = object : Migration(36, 37) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "freestyle_logs",
                    "manual_screen_time_entries",
                    "reviews",
                    "series",
                    "mascot_daily_states",
                    "bytewise_completions",
                    "bytewise_sync_event_log",
                    "bytewise_sync_meta",
                    "bytewise_planned_lectures",
                    "bytewise_session_links",
                    "bytewise_outbound_events",
                    "diary_entries",
                    "alarms",
                    "alarm_outcomes",
                    "personal_top_lists",
                    "personal_top_list_items",
                    "media_sync_tombstones",
                    "media_favourite_moments",
                    "media_watch_score_logs",
                    "media_sync_meta",
                    "flash_interruption_configs",
                    "flash_interruption_logs",
                    "gallery_categories",
                    "gallery_media",
                    "gallery_comments",
                    "gallery_stories",
                    "gallery_highlights",
                    "gallery_highlight_items",
                    "yearbook_profiles",
                    "yearbook_editions",
                    "time_capsules",
                    "yearbook_special_events",
                    "yearbook_theme_state"
                ).forEach { table ->
                    db.execSQL("DROP TABLE IF EXISTS `$table`")
                }
            }
        }

        fun getInstance(context: Context): LumaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    LumaDatabase::class.java,
                    "luma_local.db"
                )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                        MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
                        MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
                        MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21,
                        MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26,
                        MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29, MIGRATION_29_30, MIGRATION_30_31,
                        MIGRATION_31_32, MIGRATION_32_33, MIGRATION_33_34, MIGRATION_34_35, MIGRATION_35_36,
                        MIGRATION_36_37
                    )
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
