package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.MainStory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Idle Fantasy+ parallel lanes: the main story follows the session's own lane, not where the
 * player is standing. The mainland lane keeps starting queued sessions while the player is on
 * the isle, and those starts must still deliver the story's "upon selection" notes; isle
 * sessions never count, wherever the player is.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class StoryLaneTest {

    private lateinit var db: AppDatabase
    private lateinit var playerRepo: PlayerRepository
    private lateinit var storyRepo: StoryRepository
    private lateinit var sessionRepo: SessionRepository

    private val json = Json { ignoreUnknownKeys = true }
    private val impChapter = MainStory.CHAPTERS.indexOfFirst { it.id == "imp_cavern" }

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val gameData = GameDataRepository(context, json)
        playerRepo = PlayerRepository(
            db.playerDao(),
            db.questProgressDao(),
            db.farmingPatchDao(),
            json,
            DailyQuestRepository(gameData),
            WeeklyQuestRepository(gameData),
            BuffNotificationScheduler(context),
            gameData,
            BoostRepository(gameData),
            db,
        )
        storyRepo = StoryRepository(playerRepo)
        sessionRepo = SessionRepository(db.skillSessionDao(), context, json, gameData, db.playerDao(), playerRepo, storyRepo)
        runBlocking {
            playerRepo.getOrCreatePlayer()
            playerRepo.updateFlags(playerRepo.getFlags().copy(storyStarted = true, storyChapter = impChapter))
        }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun startImpCavern(isle: Boolean) = runBlocking {
        sessionRepo.startSession(
            skillName        = "combat",
            activityKey      = "imp_cavern",
            frames           = "[]",
            skillDisplayName = "Imp Cavern",
            isElderSession   = isle,
        )
    }

    @Test
    fun `mainland-lane start while standing on the isle delivers the story note`() {
        assertTrue(impChapter >= 0)
        runBlocking { playerRepo.updateFlags(playerRepo.getFlags().copy(onElderIsle = true)) }
        startImpCavern(isle = false)
        assertTrue("imp_start" in runBlocking { playerRepo.getFlags() }.storyDelivered)
    }

    @Test
    fun `isle-lane start never counts, even with the player on the mainland`() {
        startImpCavern(isle = true)
        assertFalse("imp_start" in runBlocking { playerRepo.getFlags() }.storyDelivered)
    }

    @Test
    fun `begin from the isle view is still a no-op`() {
        runBlocking {
            playerRepo.updateFlags(playerRepo.getFlags().copy(storyStarted = false, storyChapter = 0, onElderIsle = true))
            storyRepo.begin()
        }
        assertFalse(runBlocking { playerRepo.getFlags() }.storyStarted)
    }
}
