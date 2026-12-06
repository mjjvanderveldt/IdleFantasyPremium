package com.fantasyidler.repository

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fantasyidler.data.db.AppDatabase
import com.fantasyidler.data.model.OwnedPet
import com.fantasyidler.simulator.PetBattle
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Idle Fantasy+: Pet Arena XP is paid at 2×, like skill XP, and still stops at level 99. */
@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE, sdk = [34])
class PetArenaXpTest {

    private lateinit var db: AppDatabase
    private lateinit var playerRepo: PlayerRepository
    private val json = Json { ignoreUnknownKeys = true }

    @Before
    fun setup() {
        val context: Context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val gameData = GameDataRepository(context, json)
        playerRepo = PlayerRepository(
            db.playerDao(), db.questProgressDao(), db.farmingPatchDao(), json,
            DailyQuestRepository(gameData), WeeklyQuestRepository(gameData), BuffNotificationScheduler(context),
            gameData, BoostRepository(gameData), db,
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun seedPet(xp: Long) = runBlocking {
        db.playerDao().upsert(playerRepo.getOrCreatePlayer().copy(
            pets = json.encodeToString<List<OwnedPet>>(listOf(OwnedPet(id = "rock_golem", xp = xp))),
        ))
    }

    private fun petXp(): Long = runBlocking {
        json.decodeFromString<List<OwnedPet>>(playerRepo.getOrCreatePlayer().pets).single { it.id == "rock_golem" }.xp
    }

    @Test
    fun `arena XP is paid at the mod rate`() {
        seedPet(xp = 1_000L)
        val changes = runBlocking {
            playerRepo.applyPetArenaResults(petXp = mapOf("rock_golem" to 250L), items = emptyMap(), coins = 0L, wins = 1L, badge = null)
        }
        val paid = 1_000L + 250L * PlayerRepository.BASE_XP_RATE_MULTIPLIER
        assertEquals(paid, petXp())
        assertEquals(paid, changes.single().newXp)
    }

    @Test
    fun `doubled arena XP still stops at level 99`() {
        seedPet(xp = PetBattle.MAX_XP - 100L)
        runBlocking {
            playerRepo.applyPetArenaResults(petXp = mapOf("rock_golem" to 100L), items = emptyMap(), coins = 0L, wins = 1L, badge = null)
        }
        assertEquals(PetBattle.MAX_XP, petXp())
    }
}
