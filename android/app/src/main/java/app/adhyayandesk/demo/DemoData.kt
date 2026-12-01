package app.adhyayandesk.demo

import android.content.Context
import app.adhyayandesk.AppSettings
import app.adhyayandesk.data.*
import app.adhyayandesk.lock.LockStore
import app.adhyayandesk.students.buildPlan
import java.time.LocalDate

/**
 * Sample academy for sales demos. Used only by builds made with -Pdemo=true; a normal build never calls it.
 * Every name, number and amount here is invented. Phone numbers all start with 0000 (never a real mobile number), so a tap on Call or WhatsApp can never reach a real person.
 */
object DemoData {
    const val PIN = "1234"

    /** Deletes everything entered on this phone (database, photos, settings, PIN), so the next [seedOnce] starts clean. Demo builds call it at every cold start, before anything is opened. */
    fun wipe(ctx: Context) {
        ctx.databaseList().filter { it.startsWith("academy.db") }.forEach { ctx.deleteDatabase(it) }
        ctx.filesDir.listFiles()?.forEach { it.deleteRecursively() }
        ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        listOf("settings", "lock").forEach { ctx.deleteSharedPreferences(it) }
    }

    /** Fills settings and the database once, so a demo phone opens on a full, believable academy. */
    suspend fun seedOnce(ctx: Context) {
        if (AppSettings.demoSeeded) return
        AppSettings.demoSeeded = true
        AppSettings.academyName = "Sunrise Academy"
        AppSettings.academyPhone = "00000 00000"
        AppSettings.academyAddress = "FC Road, Pune"
        AppSettings.receiptPrefix = "SA"
        AppSettings.courses = "UPSC, MPSC, Banking"
        AppSettings.batches = "Morning, Evening, Weekend"
        AppSettings.setCourseFee("UPSC", 40000); AppSettings.setCourseFee("MPSC", 30000); AppSettings.setCourseFee("Banking", 18000)
        AppSettings.lockerFee = 200; AppSettings.lockerDeposit = 100
        LockStore(ctx).setPin(PIN) // before "welcomed", so the lock screen never offers to create a PIN
        AppSettings.welcomed = true

        val db = AppDb.get(ctx)
        val t = LocalDate.now()
        fun day(d: Long) = t.plusDays(d).toEpochDay()
        val sd = db.students()
        val a = sd.create(Student(name = "Aarti Patil", mobile = "0000000001", course = "MPSC", totalFee = 30000, joinedOn = day(-40), batch = "Morning", dob = t.minusYears(22).toEpochDay()), buildPlan(30000, 3, t.minusDays(35)))
        sd.insertPayment(StudentPayment(studentId = a, amount = 10000, paidOn = day(-34), mode = "UPI"))
        val r = sd.create(Student(name = "Rohan Deshmukh", mobile = "0000000002", course = "UPSC", totalFee = 25000, joinedOn = day(-70), batch = "Evening"),
            listOf(Installment(studentId = 0, number = 1, amount = 10000, dueOn = day(-60)), Installment(studentId = 0, number = 2, amount = 8000, dueOn = day(-10)), Installment(studentId = 0, number = 3, amount = 7000, dueOn = day(20))))
        sd.insertPayment(StudentPayment(studentId = r, amount = 10000, paidOn = day(-60), mode = "Cash"))
        sd.insertPayment(StudentPayment(studentId = r, amount = 3000, paidOn = day(-8), mode = "UPI", note = "Rest next week"))
        val s3 = sd.create(Student(name = "Sneha Kulkarni", mobile = "0000000003", course = "Banking", totalFee = 18000, joinedOn = day(-20), batch = "Weekend"), buildPlan(18000, 1, t.minusDays(20)))
        sd.insertPayment(StudentPayment(studentId = s3, amount = 18000, paidOn = day(0), mode = "Cash"))
        sd.create(Student(name = "Vikas Jadhav", mobile = "0000000004", course = "MPSC", totalFee = 28000, joinedOn = day(-5), batch = "Morning"), buildPlan(28000, 4, t.plusDays(3)))
        sd.create(Student(name = "Neha Gaikwad", mobile = "0000000005", course = "UPSC", totalFee = 40000, joinedOn = day(-90), batch = "Evening"), buildPlan(40000, 4, t.minusDays(90)))
        sd.create(Student(name = "Abhijeet Thorat", mobile = "0000000006", course = "MPSC", totalFee = 30000, joinedOn = day(-400), leftOn = day(-1), leftReason = "Completed the course"), buildPlan(30000, 1, t.minusDays(400)))

        val ed = db.enquiries()
        ed.insert(Enquiry(name = "Pooja Shinde", mobile = "0000000007", course = "UPSC", details = "Asked about weekend batch and fees in installments", createdOn = day(-2), followUpOn = day(0), source = "Instagram"))
        ed.insert(Enquiry(name = "Amol Pawar", mobile = "0000000008", course = "MPSC", details = "Wants demo lecture", createdOn = day(-5), followUpOn = day(-1), status = "CONTACTED", source = "Friend / referral"))
        ed.insert(Enquiry(name = "Kiran More", mobile = "0000000009", course = "Banking", createdOn = day(0), followUpOn = day(2), source = "Walk-in"))
        ed.insert(Enquiry(name = "Neha Kadam", mobile = "0000000010", course = "MPSC", createdOn = day(-6), followUpOn = day(-3), status = "JOINED", source = "Instagram"))

        val ld = db.library()
        ld.updateType(SeatType(1, "Normal", 600, 500, 100, "", "CHAIR"))
        ld.updateType(SeatType(2, "Extra leg room", 700, 500, 100, "9-16", "LEGROOM"))
        ld.insertPlan(MemberPlan(name = "3 months", months = 3, price = 1700))
        ld.insertPlan(MemberPlan(name = "6 months with locker", months = 6, price = 4200, withLocker = true))
        val names = listOf("Akash Shinde", "Priya Gaikwad", "Nikhil Bhosale", "Snehal Mane", "Omkar Kale", "Rutuja Salunkhe", "Sagar Thorat", "Komal Jagtap", "Tejas Chavan", "Manasi Joshi", "Prathamesh Ghule", "Shruti Wagh")
        val seats = listOf(1, 2, 3, 5, 6, 8, 9, 11, 12, 14, 17, 20)
        names.forEachIndexed { i, n ->
            val till = if (i == 3 || i == 7) t.minusDays(2) else t.plusDays((4 + i * 2).toLong())
            val type = if (seats[i] in 9..16) "Extra leg room" else "Normal"
            val locker = i % 3 == 0
            val fee = (if (type == "Extra leg room") 700L else 600L) + if (locker) 200 else 0
            ld.addMember(LibraryMember(name = n, mobile = "00001${(10000 + i).toString()}", seatNo = seats[i], seatType = type,
                monthlyFee = fee, deposit = 500, depositPaid = true, joinedOn = day(-25), validTill = till.toEpochDay(),
                dob = if (i == 1) t.minusYears(21).toEpochDay() else null, lockerNo = if (locker) "${i + 1}" else "", lockerFee = if (locker) 200 else 0),
                listOf(LibraryPayment(memberId = 0, kind = "DEPOSIT", amount = 500, paidOn = day(-25), mode = "Cash"),
                    LibraryPayment(memberId = 0, kind = "FEE", amount = fee, paidOn = day(-i.toLong()), mode = "UPI")))
        }
        val xd = db.expenses()
        xd.insert(Expense(category = "Rent", amount = 12000, spentOn = day(-3)))
        xd.insert(Expense(category = "Electricity", amount = 2400, spentOn = day(-2)))
        xd.insert(Expense(category = "Salary", amount = 8000, spentOn = day(-1), note = "Library attendant"))
        xd.insert(Expense(category = "Rent", amount = 12000, spentOn = t.minusMonths(1).toEpochDay()))
    }
}
