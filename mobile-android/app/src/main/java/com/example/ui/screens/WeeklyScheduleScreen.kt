package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.data.model.TimetableSlot
import com.example.data.remote.ApiClientProvider
import com.example.data.remote.NativeTeacherDayClient
import com.example.data.remote.TeacherWeekDay
import com.example.ui.theme.BrandNavy
import com.example.ui.theme.PrimaryBlue
import com.example.ui.viewmodel.Okul360UiState
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeeklyScheduleScreen(
    state: Okul360UiState,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val user = state.currentUser
    val branch = state.selectedBranchId.takeUnless { it.isBlank() || it == "all" }
    key(user.id, user.resolvedTenantId, user.permissions, user.branch_ids,
        state.workspaceOrganizationId, branch, state.serverBaseUrl) {
        val classes = state.classes.filter { it.id.isNotBlank() && (branch == null || it.branch_id == branch) }
        var selectedId by remember { mutableStateOf<String?>(null) }
        val selectedClass = classes.firstOrNull { it.id == selectedId } ?: classes.firstOrNull()
        var classPickerOpen by remember { mutableStateOf(false) }
        var retry by remember(selectedClass?.id) { mutableIntStateOf(0) }

        key(selectedClass?.id, retry) {
            val context = LocalContext.current
            val scope = remember { ApiClientProvider.interceptor.captureScope() }
            val response by produceState<Result<List<TeacherWeekDay>>?>(null) {
                val classId = selectedClass?.id ?: return@produceState
                value = try {
                    Result.success(scope.io { NativeTeacherDayClient().week(classId) })
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Result.failure(failure)
                }
            }
            val schedule = response
            val days = schedule?.getOrNull().orEmpty()
            val canShare = selectedClass != null && days.any { it.lessons.isNotEmpty() }
            var selectedDayIndex by remember(days) { mutableIntStateOf(0) }
            val selectedDay = days.getOrNull(selectedDayIndex)
            Scaffold(
                modifier = modifier.fillMaxSize(),
                topBar = {
                    TopAppBar(
                        title = { Text("Haftalık Ders Programı", fontWeight = FontWeight.Bold) },
                        navigationIcon = {
                            if (onBack != null) {
                                IconButton(onClick = onBack) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                                }
                            }
                        },
                        actions = {
                            if (canShare && selectedClass != null) {
                                IconButton(onClick = {
                                    if (!scope.current()) return@IconButton
                                    val title = "${selectedClass.name} · Haftalık Ders Programı"
                                    val text = buildString {
                                        appendLine(title)
                                        days.filter { it.lessons.isNotEmpty() }.forEach { day ->
                                            appendLine().appendLine(day.name)
                                            day.lessons.forEach { lesson ->
                                                appendLine(listOf(lesson.subject, lesson.time, lesson.location)
                                                    .filter { it.isNotBlank() }.joinToString(" · "))
                                            }
                                        }
                                    }
                                    try {
                                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, text)
                                        }, "Ders programını paylaş"))
                                    } catch (_: android.content.ActivityNotFoundException) {
                                        Toast.makeText(context, "Paylaşım menüsü açılamadı.", Toast.LENGTH_SHORT).show()
                                    }
                                }) {
                                    Icon(Icons.Default.Share, contentDescription = "Ders programını paylaş")
                                }
                            }
                        }
                    )
                }
            ) { padding ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(padding),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedClass == null) {
                        item { Text("Bu kapsamda görüntülenebilir sınıf bulunamadı.") }
                    } else {
                        item {
                            Text(selectedClass.name, style = MaterialTheme.typography.titleMedium)
                            if (classes.size > 1) {
                                Box {
                                    OutlinedButton(onClick = { classPickerOpen = true }) { Text("Sınıf Değiştir") }
                                    DropdownMenu(expanded = classPickerOpen, onDismissRequest = { classPickerOpen = false }) {
                                        classes.forEach { classroom ->
                                            DropdownMenuItem(text = { Text(classroom.name) }, onClick = {
                                                selectedId = classroom.id
                                                classPickerOpen = false
                                            })
                                        }
                                    }
                                }
                            }
                        }
                        when {
                            schedule == null -> item { Text("Ders programı yükleniyor…") }
                            schedule.isFailure -> item {
                                Text("Ders programı yüklenemedi.", color = MaterialTheme.colorScheme.error)
                                TextButton(onClick = { retry++ }) { Text("Tekrar dene") }
                            }
                            days.all { it.lessons.isEmpty() } ->
                                item { Text("Bu sınıf için kayıtlı ders programı yok.") }
                            selectedDay != null -> {
                                item {
                                    ScrollableTabRow(selectedTabIndex = selectedDayIndex, edgePadding = 0.dp) {
                                        days.forEachIndexed { index, day ->
                                            Tab(
                                                selected = selectedDayIndex == index,
                                                onClick = { selectedDayIndex = index },
                                                text = { Text(day.name) }
                                            )
                                        }
                                    }
                                }
                                if (selectedDay.lessons.isEmpty()) item { Text("Bu gün için ders kaydı yok.") }
                                items(selectedDay.lessons) { lesson ->
                                    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(lesson.subject, style = MaterialTheme.typography.titleSmall)
                                            if (lesson.time.isNotBlank()) Text(lesson.time)
                                            if (lesson.location.isNotBlank()) Text(lesson.location)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LessonDetailDialog(
    slot: TimetableSlot,
    onDismiss: () -> Unit
) {
    val subjectColor = Color(slot.color_hex)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 8.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(subjectColor)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${slot.period_number}. Ders Detayı",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = subjectColor
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Kapat")
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = slot.subject_name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = BrandNavy
                )

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Ders Saati:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(text = "${slot.start_time} - ${slot.end_time}", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Derslik / Atölye:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(text = slot.room_name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = PrimaryBlue)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(text = "Ders Öğretmeni:", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(text = slot.teacher_name, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                slot.note?.takeIf { it.isNotBlank() }?.let { note ->
                    Text(note, style = MaterialTheme.typography.bodyMedium)
                }

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Kapat", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
