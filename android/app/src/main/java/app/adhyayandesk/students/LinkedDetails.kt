package app.adhyayandesk.students

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.adhyayandesk.data.LibraryMember
import app.adhyayandesk.data.Student
import app.adhyayandesk.ui.Brand

/** The details a student and their linked Abhyasika member have in common. */
class SharedFields(val name: String, val mobile: String, val dob: Long?, val aadhaar: String)

fun Student.shared() = SharedFields(name, mobile, dob, aadhaar)
fun LibraryMember.shared() = SharedFields(name, mobile, dob, aadhaar)

/**
 * One line per detail that was changed in this edit ([old] to [new]) and still differs on the other record ([other]).
 * Empty when nothing needs to be carried over, so no question is asked.
 */
fun sharedChangeLines(old: SharedFields, new: SharedFields, other: SharedFields): List<String> = buildList {
    if (new.name != old.name && new.name != other.name) add("Name: ${other.name.ifBlank { "—" }} → ${new.name}")
    if (new.mobile != old.mobile && new.mobile != other.mobile) add("Mobile: ${other.mobile.ifBlank { "—" }} → ${new.mobile.ifBlank { "—" }}")
    if (new.dob != old.dob && new.dob != other.dob) add("Birthday: ${other.dob?.asDate() ?: "—"} → ${new.dob?.asDate() ?: "—"}")
    if (new.aadhaar != old.aadhaar && new.aadhaar != other.aadhaar) add("Aadhaar number")
}

/** The other record with only the details changed in this edit carried over. */
fun Student.takeShared(old: SharedFields, new: SharedFields) = copy(
    name = if (new.name != old.name) new.name else name,
    mobile = if (new.mobile != old.mobile) new.mobile else mobile,
    dob = if (new.dob != old.dob) new.dob else dob,
    aadhaar = if (new.aadhaar != old.aadhaar) new.aadhaar else aadhaar,
)
fun LibraryMember.takeShared(old: SharedFields, new: SharedFields) = copy(
    name = if (new.name != old.name) new.name else name,
    mobile = if (new.mobile != old.mobile) new.mobile else mobile,
    dob = if (new.dob != old.dob) new.dob else dob,
    aadhaar = if (new.aadhaar != old.aadhaar) new.aadhaar else aadhaar,
)

/** A save waiting for the answer: [both] saves here and on the linked record, [onlyHere] saves here only. */
class PendingSync(val other: String, val lines: List<String>, val both: () -> Unit, val onlyHere: () -> Unit)

/** "Update the linked record too?" Tapping outside closes it and nothing is saved yet. */
@Composable
fun SyncPrompt(p: PendingSync, onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, containerColor = Color.White, shape = RoundedCornerShape(28.dp),
        title = { Text("Update the ${p.other} too?") },
        text = { Text(p.lines.joinToString("\n") + "\n\nThey are the same person, linked.", color = Brand.Slate500) },
        confirmButton = { TextButton({ p.both(); onClose() }) { Text("Update both", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ p.onlyHere(); onClose() }) { Text("Only here", color = Brand.Slate500) } })
}
