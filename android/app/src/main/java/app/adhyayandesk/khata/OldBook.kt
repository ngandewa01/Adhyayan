package app.adhyayandesk.khata

import androidx.room.withTransaction
import app.adhyayandesk.data.AppDb
import app.adhyayandesk.data.Installment
import app.adhyayandesk.data.KhataEntry
import app.adhyayandesk.data.Student
import app.adhyayandesk.data.StudentPayment
import app.adhyayandesk.AppSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Students confirmed from the old Khatabook become normal students: what the book charged becomes the fee and its
 * installments (unequal, on the dates charged), and every payment in the book becomes a normal payment that can be
 * edited. The book lines are kept for history; payments moved to the student are no longer counted as old-book money.
 */
object OldBook {
    data class Plan(val totalFee: Long, val installments: List<Installment>, val payments: List<StudentPayment>)

    /** Payment mode from the book's note, when it says one. */
    fun modeOf(details: String): String {
        val d = details.lowercase()
        return when {
            listOf("upi", "gpay", "phonepe", "paytm").any { it in d } -> "UPI"
            listOf("bank", "neft", "imps", "cheque", "rtgs").any { it in d } -> "Bank"
            "cash" in d -> "Cash"
            else -> ""
        }
    }

    fun planFor(studentId: Long, lines: List<KhataEntry>): Plan {
        val sorted = lines.sortedWith(compareBy({ it.date }, { it.id }))
        val charges = sorted.filter { it.debit > 0 }
        val pays = sorted.filter { it.credit > 0 }.map {
            StudentPayment(studentId = studentId, amount = it.credit, paidOn = it.date, mode = modeOf(it.details), note = "From old book")
        }
        val inst = when {
            charges.isNotEmpty() -> charges.mapIndexed { i, c ->
                Installment(studentId = studentId, number = i + 1, amount = c.debit, dueOn = c.date,
                    label = if (charges.size == 1) "Fee" else "Fee ${i + 1}")
            }
            // the book has payments but no charge written: the fee is what was paid, so nothing shows as advance
            pays.isNotEmpty() -> listOf(Installment(studentId = studentId, number = 1, amount = pays.sumOf { it.amount }, dueOn = pays.first().paidOn,
                label = "Paid (old book, no charge written)"))
            else -> emptyList()
        }
        return Plan(inst.sumOf { it.amount }, inst, pays)
    }

    /** Only one conversion or repair at a time (app start and a confirmation can run together). */
    private val lock = Mutex()

    /** Converts one student, once: only while it is linked to the book and has no fee, installments or payments yet. */
    suspend fun convert(db: AppDb, s: Student) = lock.withLock { convertNow(db, s.id) }

    /** Converts every linked student not converted yet (run when the app opens). */
    suspend fun convertAll(db: AppDb) = lock.withLock {
        db.students().allStudents().filter { it.khataKey.isNotBlank() && it.totalFee == 0L }.forEach { convertNow(db, it.id) }
    }

    private suspend fun convertNow(db: AppDb, id: Long) {
        val dao = db.students()
        val s = dao.student(id).first() ?: return // read again: another run may have converted it
        if (s.khataKey.isBlank() || s.totalFee != 0L) return
        if (dao.installments(s.id).first().isNotEmpty() || dao.payments(s.id).first().isNotEmpty()) return
        val plan = planFor(s.id, db.khata().forKey(s.khataKey).filter { it.kind != "PAYMENT_MOVED" })
        if (plan.installments.isEmpty()) return
        db.withTransaction { writeConversion(db, s, plan) }
    }

    /** The writes of a conversion. The caller runs them inside one transaction. */
    private suspend fun writeConversion(db: AppDb, s: Student, plan: Plan) {
        val dao = db.students()
        dao.update(s.copy(totalFee = plan.totalFee))
        dao.insertInstallments(plan.installments)
        plan.payments.forEach { dao.insertPayment(it) }
        db.khata().movePayments(s.khataKey)
    }

    /**
     * Saves one confirmation as one unit, under the same lock as the conversions: the type, and for MPSC or Library the
     * new student with the book's fee, installments and payments. The review is marked done last.
     */
    suspend fun confirm(db: AppDb, p: Khata.Person, choice: String) = lock.withLock {
        db.withTransaction {
            db.khata().setType(p.key, choice)
            if (choice == Khata.COURSE || choice == Khata.LIBRARY) {
                val st = Student(name = p.name, mobile = p.mobile, course = if (choice == Khata.COURSE) AppSettings.courseList.first() else "Library",
                    totalFee = 0, joinedOn = p.entries.first().date, khataKey = p.key)
                val id = db.students().insert(st)
                val plan = planFor(id, db.khata().forKey(p.key).filter { it.kind != "PAYMENT_MOVED" })
                if (plan.installments.isNotEmpty()) writeConversion(db, st.copy(id = id), plan)
            }
            db.khata().setReview(p.key, "DONE")
        }
    }

    /**
     * Run inside the import transaction. A credit line that is new in the re-imported book, for a student already
     * converted, becomes one of that student's payments, so it counts as paid. Credits the book already had were
     * converted with the student (or are kept as they are), so they are not added again, and a payment the owner
     * deleted is not brought back.
     */
    suspend fun newPayments(db: AppDb, before: List<KhataEntry>, fresh: List<KhataEntry>) {
        val dao = db.students()
        val students = dao.allStudents().filter { it.khataKey.isNotBlank() }.associateBy { it.khataKey }
        val known = before.filter { it.credit > 0 }.groupingBy { Triple(it.key, it.date, it.credit) }.eachCount().toMutableMap()
        for (e in fresh.filter { it.credit > 0 }) {
            val k = Triple(e.key, e.date, e.credit)
            val n = known[k] ?: 0
            if (n > 0) { known[k] = n - 1; continue }
            val s = students[e.key] ?: continue
            if (dao.installments(s.id).first().isEmpty()) continue // not converted: the book is counted when it is confirmed
            dao.insertPayment(StudentPayment(studentId = s.id, amount = e.credit, paidOn = e.date, mode = modeOf(e.details), note = "From old book"))
        }
    }

    /**
     * Runs once per phone: puts back old-book payments that went missing after the conversion, and removes exact
     * duplicates, by comparing each student with the book. Payments added or edited by the owner are left alone.
     */
    suspend fun repairOnce(db: AppDb) = lock.withLock {
        if (AppSettings.oldBookRepaired) return@withLock
        val dao = db.students()
        for (s in dao.allStudents().filter { it.khataKey.isNotBlank() }) {
            val lines = db.khata().forKey(s.khataKey)
            if (lines.isEmpty()) continue
            val plan = planFor(s.id, lines) // the book's payments, including ones recorded in the app and moved here
            val have = dao.payments(s.id).first().filter { it.note == "From old book" }
            val want = plan.payments.groupBy { it.paidOn to it.amount }
            val got = have.groupBy { it.paidOn to it.amount }
            db.withTransaction {
                if (dao.installments(s.id).first().isEmpty() && plan.installments.isNotEmpty()) {
                    dao.insertInstallments(plan.installments)
                    if (s.totalFee == 0L) dao.update(s.copy(totalFee = plan.totalFee))
                }
                // missing: only when fewer book payments are there than the book has (an edited payment keeps the count)
                if (have.size < plan.payments.size) for ((k, w) in want) repeat(w.size - (got[k]?.size ?: 0)) { dao.insertPayment(w.first()) }
                // exact duplicates of a book payment
                for ((k, g) in got) { val n = want[k]?.size ?: g.size; g.drop(n).forEach { dao.deletePayment(it) } }
            }
        }
        AppSettings.oldBookRepaired = true
    }
}
