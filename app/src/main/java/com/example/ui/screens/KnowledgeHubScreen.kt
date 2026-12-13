package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.NoteAlt
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.KnowledgeCacheEntity
import com.example.data.local.LocalNoteEntity
import com.example.data.local.SavedDocumentEntity
import com.example.data.remote.KnowledgeItem
import com.example.ui.components.JasperSkeletonCard
import com.example.ui.components.LiquidGlassBrandPill
import com.example.ui.components.LiquidGlassSurface
import com.example.ui.components.LiquidGlassTopIconButton
import com.example.ui.components.ObsidianTexturedBackground
import com.example.ui.components.OfflineStatusBanner
import com.example.ui.components.jasperOutlinedTextFieldColors
import com.example.ui.theme.JasperError
import com.example.ui.theme.JasperOnPrimary
import com.example.ui.theme.JasperOutline
import com.example.ui.theme.JasperPrimary
import com.example.ui.theme.JasperSurface
import com.example.ui.theme.JasperSurfaceContainerHigh
import com.example.ui.theme.JasperTextMuted
import com.example.ui.theme.JasperTextPrimary
import com.example.ui.theme.JasperTextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KnowledgeHubScreen(
    documents: List<SavedDocumentEntity>,
    notes: List<LocalNoteEntity>,
    knowledgeCache: List<KnowledgeCacheEntity>,
    explorerResults: List<KnowledgeItem>,
    isSearchingKnowledge: Boolean,
    animationsEnabled: Boolean,
    isOnline: Boolean,
    webKnowledgeEnabled: Boolean,
    onNavigateBack: () -> Unit = {},
    onUploadDocument: (Uri) -> Unit,
    onDeleteDocument: (String) -> Unit,
    onAskJasper: (String) -> Unit,
    onSearchKnowledge: (String) -> Unit,
    onClearKnowledgeCache: () -> Unit,
    onSaveNote: (String, String, String, String?) -> Unit,
    onDeleteNote: (String) -> Unit
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var inspectedDoc by remember { mutableStateOf<SavedDocumentEntity?>(null) }
    var editingNote by remember { mutableStateOf<LocalNoteEntity?>(null) }
    var showNoteEditor by remember { mutableStateOf(false) }

    val docLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onUploadDocument(uri)
        }
    }

    ObsidianTexturedBackground(
        ambientCenterYRatio = 0.15f,
        ambientPeakAlpha = 0.10f
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LiquidGlassTopIconButton(
                        icon = Icons.Outlined.ChevronLeft,
                        contentDescription = "Back to chat",
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("navigate_back_button")
                    )
                    LiquidGlassBrandPill(
                        text = "Knowledge Hub",
                        icon = Icons.AutoMirrored.Outlined.LibraryBooks
                    )
                    if (selectedTab == 0) {
                        LiquidGlassTopIconButton(
                            icon = Icons.Outlined.UploadFile,
                            contentDescription = "Upload document",
                            onClick = {
                                docLauncher.launch(com.example.files.DocumentProcessor.SUPPORTED_DOCUMENT_MIME_TYPES)
                            },
                            modifier = Modifier.testTag("upload_document_action")
                        )
                    } else {
                        Spacer(Modifier.size(48.dp))
                    }
                }
            },
            floatingActionButton = {
                if (selectedTab == 2) {
                    FloatingActionButton(
                        onClick = {
                            editingNote = null
                            showNoteEditor = true
                        },
                        shape = CircleShape,
                        containerColor = JasperPrimary,
                        contentColor = JasperOnPrimary,
                        modifier = Modifier.testTag("create_note_fab")
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = "New note")
                    }
                }
            }
        ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OfflineStatusBanner(visible = !isOnline)
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = Color.Transparent,
                contentColor = JasperTextPrimary,
                indicator = { tabPositions ->
                    if (selectedTab < tabPositions.size) {
                        TabRowDefaults.SecondaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                            color = JasperPrimary
                        )
                    }
                },
                divider = { HorizontalDivider(color = JasperOutline) }
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Documents (${documents.size})") },
                    modifier = Modifier.testTag("knowledge_tab_documents")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Explore") },
                    modifier = Modifier.testTag("knowledge_tab_sources")
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Notes (${notes.size})") },
                    modifier = Modifier.testTag("knowledge_tab_notes")
                )
            }
            HorizontalDivider(color = JasperOutline)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent),
                contentAlignment = Alignment.TopCenter
            ) {
                when (selectedTab) {
                    0 -> DocumentsTabContent(
                        documents = documents,
                        onUploadClick = {
                            docLauncher.launch(com.example.files.DocumentProcessor.SUPPORTED_DOCUMENT_MIME_TYPES)
                        },
                        onInspect = { inspectedDoc = it },
                        onAskAbout = { doc ->
                            onAskJasper("Summarize and explain the key points from my uploaded document '${doc.name}'.")
                        },
                        onDelete = onDeleteDocument
                    )
                    1 -> PublicSourcesTabContent(
                        explorerResults = explorerResults,
                        knowledgeCache = knowledgeCache,
                        isSearching = isSearchingKnowledge,
                        animationsEnabled = animationsEnabled,
                        isOnline = isOnline,
                        webKnowledgeEnabled = webKnowledgeEnabled,
                        onSearch = onSearchKnowledge,
                        onClearCache = onClearKnowledgeCache
                    )
                    2 -> NotesTabContent(
                        notes = notes,
                        onEdit = { note ->
                            editingNote = note
                            showNoteEditor = true
                        },
                        onAskAbout = { note ->
                            onAskJasper("Help me expand or refine my note titled '${note.title}':\n\n${note.content.take(1000)}")
                        },
                        onDelete = onDeleteNote
                    )
                }
            }
        }
    }
    }

    inspectedDoc?.let { doc ->
        DocumentPreviewDialog(
            doc = doc,
            onDismiss = { inspectedDoc = null },
            onAskJasper = {
                inspectedDoc = null
                onAskJasper("Analyze '${doc.name}' and list the main takeaways.")
            }
        )
    }

    if (showNoteEditor) {
        NoteEditorDialog(
            existing = editingNote,
            onDismiss = { showNoteEditor = false },
            onSave = { title, content, tags ->
                onSaveNote(title, content, tags, editingNote?.id)
                showNoteEditor = false
            }
        )
    }
}

@Composable
private fun DocumentsTabContent(
    documents: List<SavedDocumentEntity>,
    onUploadClick: () -> Unit,
    onInspect: (SavedDocumentEntity) -> Unit,
    onAskAbout: (SavedDocumentEntity) -> Unit,
    onDelete: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .widthIn(max = 720.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (documents.isEmpty()) {
            item {
                LiquidGlassSurface(
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = JasperSurfaceContainerHigh,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Description, contentDescription = null, tint = JasperPrimary)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("No Documents Yet", style = MaterialTheme.typography.titleMedium, color = JasperTextPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Upload a document or text file to summarize key points and ask questions about its contents.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = onUploadClick,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JasperPrimary,
                                contentColor = JasperOnPrimary
                            ),
                            modifier = Modifier.testTag("empty_upload_document_button")
                        ) {
                            Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Choose Document")
                        }
                    }
                }
            }
        } else {
            items(documents, key = { it.id }) { doc ->
                LiquidGlassSurface(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onInspect(doc) }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = JasperPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = doc.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = JasperTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${doc.wordCount} words • ${doc.pageCount} page(s) • ${(doc.sizeBytes / 1024L).coerceAtLeast(1)} KB",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = JasperTextSecondary
                                    )
                                }
                            }
                            IconButton(onClick = { onDelete(doc.id) }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete document",
                                    tint = JasperError
                                )
                            }
                        }
                        if (doc.extractedText.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = doc.extractedText.take(220),
                                style = MaterialTheme.typography.bodySmall,
                                color = JasperTextSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onInspect(doc) },
                                shape = CircleShape,
                                border = BorderStroke(1.dp, JasperOutline)
                            ) {
                                Text("Inspect Text", color = JasperTextPrimary)
                            }
                            Button(
                                onClick = { onAskAbout(doc) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = JasperPrimary,
                                    contentColor = JasperOnPrimary
                                )
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Ask Jasper")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicSourcesTabContent(
    explorerResults: List<KnowledgeItem>,
    knowledgeCache: List<KnowledgeCacheEntity>,
    isSearching: Boolean,
    animationsEnabled: Boolean,
    isOnline: Boolean,
    webKnowledgeEnabled: Boolean,
    onSearch: (String) -> Unit,
    onClearCache: () -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    val uriHandler = LocalUriHandler.current
    val quickTopics = listOf("Kotlin Coroutines", "Quantum Computing", "Renewable Energy", "HTTP Status Codes")

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 720.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            LiquidGlassSurface(
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Public, contentDescription = null, tint = JasperPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Knowledge Search", style = MaterialTheme.typography.titleMedium, color = JasperTextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (webKnowledgeEnabled && isOnline) {
                            "Search public reference topics and save helpful summaries for offline reading."
                        } else {
                            "Searching your saved offline articles and quick references."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = JasperTextSecondary
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            label = { Text("Search topic or documentation") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = jasperOutlinedTextFieldColors(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("knowledge_search_input")
                        )
                        Button(
                            onClick = { onSearch(query) },
                            enabled = query.isNotBlank() && !isSearching,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JasperPrimary,
                                contentColor = JasperOnPrimary
                            ),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("knowledge_search_button")
                        ) {
                            Icon(Icons.Outlined.Search, contentDescription = "Search")
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        quickTopics.forEach { topic ->
                            LiquidGlassSurface(
                                shape = CircleShape,
                                isPill = true,
                                modifier = Modifier.clickable {
                                    query = topic
                                    onSearch(topic)
                                }
                            ) {
                                Text(
                                    text = topic,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JasperTextPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isSearching) {
            item {
                LiquidGlassSurface(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                ) {
                    JasperSkeletonCard(
                        animationsEnabled = animationsEnabled,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }

        if (explorerResults.isNotEmpty()) {
            item {
                Text("Search Results", style = MaterialTheme.typography.titleSmall, color = JasperTextPrimary)
            }
            items(explorerResults) { item ->
                LiquidGlassSurface(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            LiquidGlassSurface(
                                shape = CircleShape,
                                isPill = true
                            ) {
                                Text(
                                    text = item.source,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JasperTextPrimary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            if (item.url.isNotBlank()) {
                                TextButton(onClick = { runCatching { uriHandler.openUri(item.url) } }) {
                                    Text("Open Source", color = JasperPrimary)
                                    Spacer(Modifier.width(4.dp))
                                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, tint = JasperPrimary, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(item.title, style = MaterialTheme.typography.titleSmall, color = JasperTextPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = item.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary
                        )
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Offline Knowledge Cache (${knowledgeCache.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = JasperTextPrimary
                )
                if (knowledgeCache.isNotEmpty()) {
                    TextButton(onClick = onClearCache) {
                        Text("Clear Cache", color = JasperError)
                    }
                }
            }
        }

        if (knowledgeCache.isEmpty()) {
            item {
                Text(
                    "Retrieved articles are automatically cached here so Jasper can answer even when offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextMuted
                )
            }
        } else {
            items(knowledgeCache.take(20), key = { it.id }) { cached ->
                LiquidGlassSurface(
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = cached.url.isNotBlank()) {
                            runCatching { uriHandler.openUri(cached.url) }
                        }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            "${cached.source} • ${cached.title}",
                            style = MaterialTheme.typography.labelLarge,
                            color = JasperTextPrimary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = cached.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NotesTabContent(
    notes: List<LocalNoteEntity>,
    onEdit: (LocalNoteEntity) -> Unit,
    onAskAbout: (LocalNoteEntity) -> Unit,
    onDelete: (String) -> Unit
) {
    var search by rememberSaveable { mutableStateOf("") }
    val filtered = remember(notes, search) {
        if (search.isBlank()) notes else {
            val q = search.lowercase()
            notes.filter {
                it.title.lowercase().contains(q) ||
                    it.content.lowercase().contains(q) ||
                    it.tags.lowercase().contains(q)
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .widthIn(max = 720.dp)
            .fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (notes.isNotEmpty()) {
            item {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Filter notes...") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = jasperOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (filtered.isEmpty()) {
            item {
                LiquidGlassSurface(
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            Icons.Outlined.NoteAlt,
                            contentDescription = null,
                            tint = JasperPrimary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("No Notes Saved", style = MaterialTheme.typography.titleMedium, color = JasperTextPrimary)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Create notes here or save summaries from the Agent Workspace. Notes stay private to your account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { note ->
                val dateLabel = remember(note.updatedAtMillis) {
                    SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(note.updatedAtMillis))
                }
                LiquidGlassSurface(
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEdit(note) }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(note.title, style = MaterialTheme.typography.titleSmall, color = JasperTextPrimary)
                                Text(
                                    text = if (note.tags.isNotBlank()) "$dateLabel • ${note.tags}" else dateLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = JasperTextMuted
                                )
                            }
                            Row {
                                IconButton(onClick = { onEdit(note) }) {
                                    Icon(Icons.Outlined.Edit, contentDescription = "Edit note", tint = JasperTextPrimary)
                                }
                                IconButton(onClick = { onDelete(note.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete note", tint = JasperError)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = note.content,
                            style = MaterialTheme.typography.bodySmall,
                            color = JasperTextSecondary,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(10.dp))
                        TextButton(onClick = { onAskAbout(note) }) {
                            Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = null, tint = JasperPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Discuss with Jasper", color = JasperPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocumentPreviewDialog(
    doc: SavedDocumentEntity,
    onDismiss: () -> Unit,
    onAskJasper: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JasperSurface,
        titleContentColor = JasperTextPrimary,
        textContentColor = JasperTextSecondary,
        shape = RoundedCornerShape(24.dp),
        title = { Text(doc.name) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    "${doc.wordCount} words • ${doc.pageCount} page(s) • ${doc.mimeType}",
                    style = MaterialTheme.typography.labelSmall,
                    color = JasperTextPrimary
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = doc.extractedText.ifBlank { "No text content was extracted from this file." },
                    style = MaterialTheme.typography.bodySmall,
                    color = JasperTextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onAskJasper,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = JasperPrimary,
                    contentColor = JasperOnPrimary
                )
            ) {
                Text("Ask Jasper")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = JasperTextSecondary) }
        }
    )
}

@Composable
private fun NoteEditorDialog(
    existing: LocalNoteEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var content by remember { mutableStateOf(existing?.content ?: "") }
    var tags by remember { mutableStateOf(existing?.tags ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = JasperSurface,
        titleContentColor = JasperTextPrimary,
        textContentColor = JasperTextSecondary,
        shape = RoundedCornerShape(22.dp),
        title = { Text(if (existing == null) "New Note" else "Edit Note") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = jasperOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Content") },
                    minLines = 4,
                    maxLines = 8,
                    shape = RoundedCornerShape(12.dp),
                    colors = jasperOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tags (comma-separated)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = jasperOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(title, content, tags) },
                enabled = content.isNotBlank() || title.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = JasperPrimary,
                    contentColor = JasperOnPrimary
                )
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
