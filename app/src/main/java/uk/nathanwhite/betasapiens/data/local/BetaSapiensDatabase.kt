package uk.nathanwhite.betasapiens.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import uk.nathanwhite.betasapiens.security.EncryptedDatabaseKeyStore

@Database(
    entities = [SubjectEntity::class, GradeEntity::class, HomeworkEntity::class, HomeworkSubtaskEntity::class,
        CourseEntity::class, DetectedChangeEntity::class, SimulationScenarioEntity::class,
        SimulatedGradeEntity::class, GoalEntity::class, NotificationEntity::class, ClassComparisonEntity::class],
    version = 4,
    exportSchema = true,
)
abstract class BetaSapiensDatabase : RoomDatabase() {
    abstract fun grades(): GradeDao
    abstract fun classComparisons(): ClassComparisonDao
    abstract fun subjects(): SubjectDao
    abstract fun homework(): HomeworkDao
    abstract fun courses(): CourseDao
    abstract fun detectedChanges(): DetectedChangeDao
    abstract fun scenarios(): ScenarioDao
    abstract fun goals(): GoalDao
    abstract fun notifications(): NotificationDao

    companion object {
        private const val DATABASE_NAME = "betasapiens.db"
        private val migration1To2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE grades ADD COLUMN subjectWeight REAL")
                db.execSQL("ALTER TABLE grades ADD COLUMN publishedAt INTEGER")
                db.execSQL("ALTER TABLE grades ADD COLUMN comment TEXT")
            }
        }
        private val migration2To3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE grades ADD COLUMN reportedSubjectAverage REAL")
                db.execSQL("ALTER TABLE grades ADD COLUMN reportedGeneralAverage REAL")
            }
        }
        private val migration3To4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `class_grade_stats` (`scope` TEXT NOT NULL, `period` TEXT NOT NULL, `subject` TEXT NOT NULL, `gradeId` TEXT NOT NULL, `mean` REAL, `min` REAL, `max` REAL, `personal` REAL, `rank` INTEGER, `isGroup` INTEGER NOT NULL, PRIMARY KEY(`scope`, `period`, `subject`, `gradeId`))")
            }
        }
        @Volatile private var instance: BetaSapiensDatabase? = null

        fun get(context: Context): BetaSapiensDatabase = instance ?: synchronized(this) {
            instance ?: openWithCacheRecovery(context.applicationContext).also { instance = it }
        }

        private fun openWithCacheRecovery(context: Context): BetaSapiensDatabase {
            val keyStore = EncryptedDatabaseKeyStore(context)
            var database: BetaSapiensDatabase? = null
            return try {
                database = build(context, keyStore.passphrase())
                database.openHelper.writableDatabase
                database
            } catch (error: Throwable) {
                database?.close()
                val evidence = generateSequence(error) { it.cause }
                    .joinToString(" | ") { "${it::class.java.name}: ${it.message.orEmpty()}" }
                if (!DatabaseRecoveryPolicy.shouldRecreate(evidence)) throw error

                // Only reached when the file can never be decrypted again (see DatabaseRecoveryPolicy).
                keyStore.reset()
                context.deleteDatabase(DATABASE_NAME)
                build(context, keyStore.passphrase()).also { recovered ->
                    recovered.openHelper.writableDatabase
                }
            }
        }

        private fun build(context: Context, passphrase: ByteArray): BetaSapiensDatabase {
            // Required at the exact use-site: workers/providers may reach Room independently
            // from the activity lifecycle.
            SqlCipherBootstrap.load()
            val factory = SupportOpenHelperFactory(passphrase, null, true)
            return Room.databaseBuilder(context, BetaSapiensDatabase::class.java, DATABASE_NAME)
                .openHelperFactory(factory)
                .addMigrations(migration1To2, migration2To3, migration3To4)
                .build()
        }
    }
}
