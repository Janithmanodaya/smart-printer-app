package com.swiftprint.pro.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.swiftprint.pro.domain.ColorMode
import com.swiftprint.pro.domain.CompressionProfile
import com.swiftprint.pro.domain.DuplexMode
import com.swiftprint.pro.domain.ImageFitMode
import com.swiftprint.pro.domain.MediaType
import com.swiftprint.pro.domain.NupLayout
import com.swiftprint.pro.domain.PaperSize
import com.swiftprint.pro.domain.PrintQualityMode
import com.swiftprint.pro.domain.WatermarkType

@Database(
    entities = [
        PrinterProfileEntity::class,
        PresetEntity::class,
        PrintJobEntity::class,
        PrintHistoryEntity::class,
        SavedDraftEntity::class,
        ErrorLogEntity::class
    ],
    version = 3,
    exportSchema = false
)
abstract class SwiftPrintDatabase : RoomDatabase() {
    abstract fun printerDao(): PrinterDao
    abstract fun presetDao(): PresetDao
    abstract fun printJobDao(): PrintJobDao
    abstract fun printHistoryDao(): PrintHistoryDao
    abstract fun savedDraftDao(): SavedDraftDao
    abstract fun errorLogDao(): ErrorLogDao

    companion object {
        @Volatile
        private var INSTANCE: SwiftPrintDatabase? = null

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `error_logs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `timestamp` INTEGER NOT NULL,
                        `severity` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `details` TEXT NOT NULL,
                        `printerName` TEXT NOT NULL,
                        `documentName` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): SwiftPrintDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SwiftPrintDatabase::class.java,
                    "swiftprint_pro.db"
                )
                    .addMigrations(MIGRATION_2_3)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }

        fun defaultPresets(): List<PresetEntity> = listOf(
            PresetEntity(
                name = "Fast B&W Draft",
                iconKey = "bolt",
                colorMode = ColorMode.BLACK_AND_WHITE.name,
                duplexMode = DuplexMode.SINGLE_SIDED.name,
                paperSize = PaperSize.A4.name,
                quality = PrintQualityMode.DRAFT.name,
                compression = CompressionProfile.TURBO_150.name,
                nupLayout = NupLayout.ONE_UP.name,
                copies = 1,
                collate = true,
                watermark = WatermarkType.NONE.name,
                isBuiltIn = true,
                sortOrder = 0
            ),
            PresetEntity(
                name = "Business Color A4",
                iconKey = "description",
                colorMode = ColorMode.COLOR.name,
                duplexMode = DuplexMode.SINGLE_SIDED.name,
                paperSize = PaperSize.A4.name,
                quality = PrintQualityMode.NORMAL.name,
                compression = CompressionProfile.BALANCED_200.name,
                nupLayout = NupLayout.ONE_UP.name,
                copies = 1,
                collate = true,
                watermark = WatermarkType.NONE.name,
                isBuiltIn = true,
                sortOrder = 1
            ),
            PresetEntity(
                name = "Eco 2-Sided Handout",
                iconKey = "menu_book",
                colorMode = ColorMode.BLACK_AND_WHITE.name,
                duplexMode = DuplexMode.SMART_MANUAL.name,
                paperSize = PaperSize.A4.name,
                quality = PrintQualityMode.NORMAL.name,
                compression = CompressionProfile.TURBO_150.name,
                nupLayout = NupLayout.TWO_UP.name,
                copies = 1,
                collate = true,
                watermark = WatermarkType.NONE.name,
                isBuiltIn = true,
                sortOrder = 2
            ),
            PresetEntity(
                name = "Photo 4x6 Glossy",
                iconKey = "photo",
                colorMode = ColorMode.COLOR.name,
                duplexMode = DuplexMode.SINGLE_SIDED.name,
                paperSize = PaperSize.PHOTO_4X6.name,
                mediaType = MediaType.PHOTO_GLOSSY.name,
                imageFitMode = ImageFitMode.BORDERLESS_FILL.name,
                photoVividBoost = true,
                quality = PrintQualityMode.HIGH.name,
                compression = CompressionProfile.ORIGINAL.name,
                nupLayout = NupLayout.ONE_UP.name,
                copies = 1,
                collate = true,
                watermark = WatermarkType.NONE.name,
                isBuiltIn = true,
                sortOrder = 3
            ),
            PresetEntity(
                name = "A4 Glossy Poster",
                iconKey = "photo",
                colorMode = ColorMode.COLOR.name,
                duplexMode = DuplexMode.SINGLE_SIDED.name,
                paperSize = PaperSize.A4.name,
                mediaType = MediaType.PHOTO_GLOSSY.name,
                imageFitMode = ImageFitMode.BORDERLESS_FILL.name,
                photoVividBoost = true,
                quality = PrintQualityMode.HIGH.name,
                compression = CompressionProfile.HIGH_300.name,
                nupLayout = NupLayout.ONE_UP.name,
                copies = 1,
                collate = true,
                watermark = WatermarkType.NONE.name,
                isBuiltIn = true,
                sortOrder = 4
            )
        )
    }
}
