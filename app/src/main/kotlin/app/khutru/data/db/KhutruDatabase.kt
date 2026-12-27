package app.khutru.data.db

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        AccountEntity::class, AccountShareEntity::class, CategoryEntity::class, PayeeEntity::class,
        TxnEntity::class, TxnLineEntity::class, TagEntity::class, TxnTagEntity::class,
        AttachmentEntity::class, BudgetEntity::class, BudgetLimitEntity::class,
        RecurringRuleEntity::class, TemplateEntity::class, RuleEntity::class, LoanEntity::class,
        FxRateEntity::class, InboxItemEntity::class, AuditLogEntity::class, PersonEntity::class, GoalEntity::class,
    ],
    version = 8,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
        AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8)],
    exportSchema = true,
)
abstract class KhutruDatabase : RoomDatabase() {
    abstract fun accounts(): AccountDao
    abstract fun shares(): AccountShareDao
    abstract fun categories(): CategoryDao
    abstract fun payees(): PayeeDao
    abstract fun people(): PersonDao
    abstract fun tags(): TagDao
    abstract fun txns(): TxnDao
    abstract fun budgets(): BudgetDao
    abstract fun recurring(): RecurringDao
    abstract fun templates(): TemplateDao
    abstract fun rules(): RuleDao
    abstract fun loans(): LoanDao
    abstract fun goals(): GoalDao
    abstract fun fxRates(): FxRateDao
    abstract fun inbox(): InboxDao
    abstract fun audit(): AuditDao
    abstract fun attachments(): AttachmentDao
    abstract fun sample(): SampleDao

    companion object {
        fun build(context: Context): KhutruDatabase =
            Room.databaseBuilder(context, KhutruDatabase::class.java, "khutru.db").build()
    }
}
