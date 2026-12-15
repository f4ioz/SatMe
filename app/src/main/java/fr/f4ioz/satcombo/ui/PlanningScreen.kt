/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EventNote
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.f4ioz.satcombo.MainViewModel
import fr.f4ioz.satcombo.UiState
import fr.f4ioz.satcombo.data.FichePlanningTelephone
import fr.f4ioz.satcombo.domain.FichePlanning
import fr.f4ioz.satcombo.domain.FuseauPlanning
import fr.f4ioz.satcombo.domain.LieuPlanning
import fr.f4ioz.satcombo.domain.LieuxPlanning
import fr.f4ioz.satcombo.location.Maidenhead
import fr.f4ioz.satcombo.domain.PlanningDemo
import fr.f4ioz.satcombo.i18n.I18n
import fr.f4ioz.satcombo.i18n.t
import fr.f4ioz.satcombo.i18n.tf
import fr.f4ioz.satcombo.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.TimeZone

/**
 * « Planning »: every pass of the chosen satellites in a window (start and
 * end, up to 30 days), above a minimum elevation, with the overlaps; then the
 * A4 sheet to take along (PDF) and the short texts to share (WhatsApp, X).
 * The same engine and the same sheet as SatMe-PC ([PlanningDemo],
 * [FichePlanning]). Pure calculation on the elements held; nothing is sent
 * but through Android's share sheet, where the owner picks the recipient.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanningScreen(ui: UiState, vm: MainViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // The zone of the local hours: automatic (the phone's) or one picked in the platform's list; UTC is always shown too.
    val zoneAuto = remember { ZoneId.systemDefault() }
    var fuseauId by remember { mutableStateOf(vm.fuseauPlanning()) }
    var choixFuseau by remember { mutableStateOf(false) }
    val zone = remember(fuseauId) { FuseauPlanning.resout(fuseauId, zoneAuto) }
    val tzLoc = remember(zone) { TimeZone.getTimeZone(zone) }

    // The window: from the next full hour, for 24 h.
    var deMs by rememberSaveable { mutableLongStateOf((System.currentTimeMillis() / 3_600_000L + 1) * 3_600_000L) }
    var aMs by rememberSaveable { mutableLongStateOf(((System.currentTimeMillis() / 3_600_000L + 1) + 24) * 3_600_000L) }
    var minEl by rememberSaveable { mutableIntStateOf(10) }
    var choisis by remember { mutableStateOf<Set<Int>?>(null) }
    var filtre by rememberSaveable { mutableStateOf("") }
    var calcule by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var fiche by remember { mutableStateOf<FichePlanning.Donnees?>(null) }
    var pickDate by remember { mutableIntStateOf(0) }   // 1 = start, 2 = end
    var pickTime by remember { mutableIntStateOf(0) }

    // The place: the usual station (the settings', never changed here), a saved place, or one typed.
    var carnet by remember { mutableStateOf(vm.carnetLieuxPlanning()) }
    var choix by rememberSaveable { mutableStateOf(LieuxPlanning.Choix.HABITUEL) }
    var enreg by rememberSaveable { mutableStateOf("") }
    var locTxt by rememberSaveable { mutableStateOf("") }
    var latTxt by rememberSaveable { mutableStateOf("") }
    var lonTxt by rememberSaveable { mutableStateOf("") }
    var altTxt by rememberSaveable { mutableStateOf("") }
    var nomTxt by rememberSaveable { mutableStateOf("") }
    val altQth = ui.observer?.altMeters ?: 0.0
    val lieu = LieuxPlanning.resout(choix, carnet, enreg, locTxt, latTxt, lonTxt, altTxt, nomTxt, altQth)
    val lieuValide = choix == LieuxPlanning.Choix.HABITUEL || lieu != null
    val lieuAutre = lieu != null && ui.observer?.let { !LieuxPlanning.estHabituel(lieu, it, Maidenhead.fromLatLon(it.latDeg, it.lonDeg)) } != false
    fun prendPosition() {
        scope.launch {
            val o = vm.positionTelephonePlanning()
            if (o == null) Toast.makeText(ctx, t("plan_lieu_pas_de_fix"), Toast.LENGTH_LONG).show()
            else {
                choix = LieuxPlanning.Choix.LATLON; latTxt = String.format(java.util.Locale.US, "%.5f", o.latDeg); lonTxt = String.format(java.util.Locale.US, "%.5f", o.lonDeg)
                altTxt = Math.round(o.altMeters).toString()
            }
        }
    }
    val demandePosition = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.any { it }) prendPosition() else Toast.makeText(ctx, t("plan_lieu_pas_de_fix"), Toast.LENGTH_LONG).show()
    }

    val sats = remember(ui.satellites) { ui.satellites.distinctBy { it.catalogNumber }.sortedBy { it.name.lowercase() } }
    // The favourites ticked to begin with.
    val coches = choisis ?: sats.map { it.catalogNumber }.filter { it in ui.favorites }.toSet()
    val visibles = remember(sats, filtre) { sats.filter { filtre.isBlank() || it.name.contains(filtre.trim(), ignoreCase = true) } }

    val fmtLoc = remember(zone) { DateTimeFormatter.ofPattern("EEE d MMM yyyy HH:mm", I18n.locale()).withZone(zone) }
    val fmtH = remember(zone) { DateTimeFormatter.ofPattern("HH:mm", I18n.locale()).withZone(zone) }
    val fmtU = remember { DateTimeFormatter.ofPattern("HH:mm", I18n.locale()).withZone(ZoneOffset.UTC) }

    // The tab shown, kept for the session (also when coming back to Planning).
    var onglet by remember { mutableIntStateOf(ongletPlanningSession) }
    fun changeOnglet(o: Int) { onglet = o; ongletPlanningSession = o }

    fun lanceCalcul() {
        message = null
        when {
            aMs <= deMs -> message = t("plan_fin_avant")
            coches.isEmpty() -> message = t("plan_aucun_sat")
            !lieuValide -> message = t("plan_lieu_invalide")
            ui.observer == null && lieu == null -> message = t("plan_pas_de_position")
            else -> {
                calcule = true; fiche = null
                scope.launch {
                    val r = runCatching { vm.fichePlanning(coches, deMs, aMs, minEl.toDouble(), zone, lieu) }.getOrNull()
                    calcule = false
                    if (r == null) message = t("plan_pas_de_position") else { fiche = r; changeOnglet(ONGLET_PASSAGES) }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        // A compact head: one short line and the button, always in sight whatever the tab.
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tf("plan_intro_court", PlanningDemo.JOURS_MAX), color = TextLo, fontSize = 11.sp, maxLines = 2)
            Button(
                onClick = { lanceCalcul() },
                enabled = !calcule,
                colors = ButtonDefaults.buttonColors(containerColor = Cyan),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp)
            ) {
                val encre = if (isDarkTheme()) Color(0xFF00201D) else Color.White
                if (calcule) { CircularProgressIndicator(color = encre, strokeWidth = 2.dp, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(8.dp)) }
                Text(if (calcule) t("plan_calcul_en_cours") else t("plan_calcule"), color = encre, fontWeight = FontWeight.Bold)
            }
            message?.let { Text(it, color = Magenta, fontSize = 12.sp) }
        }
        TabRow(selectedTabIndex = onglet, containerColor = SpaceBg, contentColor = Cyan) {
            listOf(
                Triple(ONGLET_FENETRE, Icons.Default.Tune, t("plan_onglet_fenetre")),
                Triple(ONGLET_SATS, Icons.Default.SatelliteAlt, tf("plan_onglet_sats", coches.size)),
                Triple(ONGLET_PASSAGES, Icons.Default.EventNote,
                    fiche?.let { tf("plan_onglet_passages_n", it.creneaux.size) } ?: t("plan_onglet_passages")),
            ).forEach { (o, icone, nom) ->
                Tab(selected = onglet == o, onClick = { changeOnglet(o) }, selectedContentColor = Cyan, unselectedContentColor = TextLo) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 6.dp)) {
                        Icon(icone, contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(nom, fontSize = 11.sp, maxLines = 1, softWrap = false)
                    }
                }
            }
        }

        if (onglet == ONGLET_FENETRE) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(color = SpaceCard, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InstantLigne(t("plan_debut"), deMs, fmtLoc, { pickDate = 1 }, { pickTime = 1 })
                InstantLigne(t("plan_fin"), aMs, fmtLoc, { pickDate = 2 }, { pickTime = 2 })
                Text(t("plan_elmin"), color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0, 5, 10, 15, 20, 30).forEach { v ->
                        FilterChip(selected = minEl == v, onClick = { minEl = v }, label = { Text("$v°", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Cyan.copy(alpha = 0.25f), selectedLabelColor = Cyan))
                    }
                }
                Text(t("plan_fuseau"), color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val cs = FilterChipDefaults.filterChipColors(selectedContainerColor = Cyan.copy(alpha = 0.25f), selectedLabelColor = Cyan)
                    FilterChip(selected = fuseauId.isBlank(), colors = cs, onClick = { fuseauId = ""; vm.enregistreFuseauPlanning("") },
                        label = { Text(tf("plan_fuseau_auto", zoneAuto.id), fontSize = 12.sp) })
                    FilterChip(selected = fuseauId.isNotBlank(), colors = cs, onClick = { choixFuseau = true },
                        label = { Text(if (fuseauId.isBlank()) t("plan_fuseau_choisir") else fuseauId, fontSize = 12.sp) })
                }
            }
        }

        Surface(color = SpaceCard, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(t("plan_lieu"), color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val cs = FilterChipDefaults.filterChipColors(selectedContainerColor = Cyan.copy(alpha = 0.25f), selectedLabelColor = Cyan)
                    FilterChip(selected = choix == LieuxPlanning.Choix.HABITUEL, onClick = { choix = LieuxPlanning.Choix.HABITUEL }, colors = cs,
                        label = { Text(t("plan_lieu_station"), fontSize = 12.sp) })
                    carnet.lieux.forEach { l ->
                        FilterChip(selected = choix == LieuxPlanning.Choix.ENREGISTRE && enreg == l.nom, colors = cs,
                            onClick = { choix = LieuxPlanning.Choix.ENREGISTRE; enreg = l.nom; nomTxt = l.nom; altTxt = "" },
                            label = { Text(l.nom, fontSize = 12.sp) })
                    }
                    FilterChip(selected = choix == LieuxPlanning.Choix.LOCATOR, onClick = { choix = LieuxPlanning.Choix.LOCATOR }, colors = cs, label = { Text(t("plan_lieu_locator"), fontSize = 12.sp) })
                    FilterChip(selected = choix == LieuxPlanning.Choix.LATLON, onClick = { choix = LieuxPlanning.Choix.LATLON }, colors = cs, label = { Text(t("plan_lieu_latlon"), fontSize = 12.sp) })
                }
                if (choix == LieuxPlanning.Choix.LOCATOR) {
                    OutlinedTextField(value = locTxt, onValueChange = { locTxt = it.take(6).uppercase() }, singleLine = true, isError = lieu == null,
                        label = { Text(t("plan_lieu_loc"), fontSize = 12.sp) }, modifier = Modifier.fillMaxWidth())
                }
                if (choix == LieuxPlanning.Choix.LATLON) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = latTxt, onValueChange = { latTxt = it }, singleLine = true, label = { Text(t("plan_lieu_lat"), fontSize = 12.sp) }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = lonTxt, onValueChange = { lonTxt = it }, singleLine = true, label = { Text(t("plan_lieu_lon"), fontSize = 12.sp) }, modifier = Modifier.weight(1f))
                    }
                }
                if (choix != LieuxPlanning.Choix.HABITUEL) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = altTxt, onValueChange = { altTxt = it }, singleLine = true, label = { Text(t("plan_lieu_alt"), fontSize = 12.sp) }, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = nomTxt, onValueChange = { nomTxt = it }, singleLine = true, label = { Text(t("plan_lieu_nom"), fontSize = 12.sp) }, modifier = Modifier.weight(1f))
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistChip(onClick = {
                            val ok = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                                .any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
                            if (ok) prendPosition() else demandePosition.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }, label = { Text(t("plan_lieu_tel"), fontSize = 12.sp) })
                        AssistChip(enabled = lieu != null, onClick = {
                            val l = lieu?.let { LieuPlanning(nomTxt.trim(), it.locator, it.latDeg, it.lonDeg, it.altM) }
                            val c = l?.let { carnet.ajoute(it) }
                            if (c == null) Toast.makeText(ctx, t("plan_lieu_nom_requis"), Toast.LENGTH_SHORT).show()
                            else { carnet = c; vm.enregistreCarnetLieuxPlanning(c); choix = LieuxPlanning.Choix.ENREGISTRE; enreg = l.nom; altTxt = ""
                                Toast.makeText(ctx, t("plan_lieu_enregistre"), Toast.LENGTH_SHORT).show() }
                        }, label = { Text(t("plan_lieu_enreg"), fontSize = 12.sp) })
                        if (choix == LieuxPlanning.Choix.ENREGISTRE) {
                            AssistChip(onClick = {
                                val c = carnet.renomme(enreg, nomTxt)
                                if (c == null) Toast.makeText(ctx, t("plan_lieu_pris"), Toast.LENGTH_SHORT).show()
                                else { carnet = c; vm.enregistreCarnetLieuxPlanning(c); enreg = nomTxt.trim() }
                            }, label = { Text(t("plan_lieu_renomme"), fontSize = 12.sp) })
                            AssistChip(onClick = {
                                val c = carnet.supprime(enreg); carnet = c; vm.enregistreCarnetLieuxPlanning(c)
                                choix = LieuxPlanning.Choix.HABITUEL; enreg = ""
                            }, label = { Text(t("plan_lieu_supprime"), fontSize = 12.sp) })
                        }
                    }
                    if (!lieuValide) Text(t("plan_lieu_invalide"), color = Magenta, fontSize = 12.sp)
                    else if (lieu != null) {
                        Text(tf("plan_lieu_titre", lieu.etiquette), color = TextHi, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        if (lieuAutre) Text("⚠ " + t("plan_lieu_avert"), color = Amber, fontSize = 12.sp)
                    }
                }
            }
        }
        }

        if (onglet == ONGLET_SATS) Column(Modifier.fillMaxSize().padding(14.dp)) {
        Surface(color = SpaceCard, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().weight(1f)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tf("plan_nb_sats", coches.size, sats.size), color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    AssistChip(onClick = { choisis = sats.map { it.catalogNumber }.filter { it in ui.favorites }.toSet() }, label = { Text(t("plan_favoris"), fontSize = 12.sp) })
                    AssistChip(onClick = { choisis = emptySet() }, label = { Text(t("plan_aucun"), fontSize = 12.sp) })
                    AssistChip(onClick = { choisis = visibles.map { it.catalogNumber }.toSet() }, label = { Text(t("plan_tous"), fontSize = 12.sp) })
                }
                OutlinedTextField(value = filtre, onValueChange = { filtre = it }, singleLine = true,
                    label = { Text(t("plan_filtre"), fontSize = 12.sp) }, modifier = Modifier.fillMaxWidth())
                // The list takes the rest of the tab and scrolls by itself.
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    items(visibles, key = { it.catalogNumber }) { s ->
                        val on = s.catalogNumber in coches
                        Row(Modifier.fillMaxWidth().clickable {
                            choisis = if (on) coches - s.catalogNumber else coches + s.catalogNumber
                        }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = on, onCheckedChange = { choisis = if (on) coches - s.catalogNumber else coches + s.catalogNumber })
                            Text(s.name, color = TextHi, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            if (s.catalogNumber in ui.favorites) Text("★", color = Amber, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        }

        if (onglet == ONGLET_PASSAGES) Column(Modifier.fillMaxSize()) {
            val d = fiche
            if (d == null) Text(t("plan_passages_attente"), color = TextLo, fontSize = 12.sp, modifier = Modifier.padding(14.dp))
            else {
                // The sheet and the shares on a fixed bar above the list: no scrolling down to reach them.
                ActionsPlanning(d, ctx)
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ListePassages(d, fmtH, fmtU, fmtLoc, minEl)
                    Text(t("plan_note_partage"), color = TextLo, fontSize = 11.sp)
                }
            }
        }
    }

    if (choixFuseau) {
        var q by remember { mutableStateOf("") }
        val tous = remember { FuseauPlanning.ids() }
        val liste = remember(q) { FuseauPlanning.filtre(q, tous) }
        AlertDialog(
            onDismissRequest = { choixFuseau = false },
            confirmButton = { TextButton(onClick = { choixFuseau = false }) { Text(t("cancel"), color = TextLo) } },
            title = { Text(t("plan_fuseau"), color = TextHi) },
            text = {
                Column {
                    OutlinedTextField(value = q, onValueChange = { q = it }, singleLine = true, label = { Text(t("plan_filtre"), fontSize = 12.sp) }, modifier = Modifier.fillMaxWidth())
                    LazyColumn(Modifier.fillMaxWidth().height(260.dp)) {
                        items(liste, key = { it }) { id ->
                            Text(id, color = if (id == fuseauId) Cyan else TextHi, fontSize = 14.sp,
                                modifier = Modifier.fillMaxWidth().clickable { fuseauId = id; vm.enregistreFuseauPlanning(id); choixFuseau = false }.padding(vertical = 8.dp))
                        }
                    }
                }
            })
    }

    if (pickDate != 0) {
        val ms = if (pickDate == 1) deMs else aMs
        val cal = Calendar.getInstance(tzLoc).apply { timeInMillis = ms }
        // DatePicker works in UTC midnight: pass UTC midnight of the shown local day.
        val utcMidnight = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        }.timeInMillis
        val dp = rememberDatePickerState(initialSelectedDateMillis = utcMidnight)
        val which = pickDate
        DatePickerDialog(
            onDismissRequest = { pickDate = 0 },
            confirmButton = {
                TextButton(onClick = {
                    dp.selectedDateMillis?.let { sel ->
                        val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = sel }
                        val n = Calendar.getInstance(tzLoc).apply {
                            timeInMillis = ms
                            set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
                        }.timeInMillis
                        if (which == 1) deMs = n else aMs = n
                    }
                    pickDate = 0
                }) { Text(t("ok"), color = Cyan) }
            },
            dismissButton = { TextButton(onClick = { pickDate = 0 }) { Text(t("cancel"), color = TextLo) } }
        ) { DatePicker(state = dp) }
    }

    if (pickTime != 0) {
        val which = pickTime
        val ms = if (which == 1) deMs else aMs
        val cal = Calendar.getInstance(tzLoc).apply { timeInMillis = ms }
        val tp = rememberTimePickerState(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), true)
        AlertDialog(
            onDismissRequest = { pickTime = 0 },
            confirmButton = {
                TextButton(onClick = {
                    val n = Calendar.getInstance(tzLoc).apply {
                        timeInMillis = ms; set(Calendar.HOUR_OF_DAY, tp.hour); set(Calendar.MINUTE, tp.minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                    }.timeInMillis
                    if (which == 1) deMs = n else aMs = n
                    pickTime = 0
                }) { Text(t("ok"), color = Cyan) }
            },
            dismissButton = { TextButton(onClick = { pickTime = 0 }) { Text(t("cancel"), color = TextLo) } },
            title = { Text(if (which == 1) t("plan_debut") else t("plan_fin"), color = TextHi) },
            text = { TimePicker(state = tp) })
    }
}

/** One instant of the window: the day and the hour, each a button to change it. */
@Composable
private fun InstantLigne(libelle: String, ms: Long, fmt: DateTimeFormatter, surDate: () -> Unit, surHeure: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(libelle, color = TextLo, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp))
        val txt = fmt.format(Instant.ofEpochMilli(ms))
        OutlinedButton(onClick = surDate, modifier = Modifier.weight(1f)) { Text(txt.substringBeforeLast(' '), color = Cyan, fontSize = 13.sp, maxLines = 1) }
        OutlinedButton(onClick = surHeure) { Text(txt.substringAfterLast(' '), color = Cyan, fontSize = 13.sp, fontFamily = FontFamily.Monospace) }
    }
}

/** The tabs of the screen; the one shown is kept for the session. */
private const val ONGLET_FENETRE = 0
private const val ONGLET_SATS = 1
private const val ONGLET_PASSAGES = 2
private var ongletPlanningSession = ONGLET_FENETRE

/** The passes found and the warning about old elements. */
@Composable
private fun ListePassages(d: FichePlanning.Donnees, fmtH: DateTimeFormatter, fmtU: DateTimeFormatter, fmtLoc: DateTimeFormatter, minEl: Int) {
    val avert = remember(d) { FichePlanning.avertissement(d) }
    val l = d.creneaux
    val maxAffiche = 150

    Surface(color = SpaceCard, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tf("plan_titre_res", l.size), color = TextHi, fontWeight = FontWeight.Black, fontSize = 15.sp)
            Text(fmtLoc.format(Instant.ofEpochMilli(d.deMs)) + " → " + fmtLoc.format(Instant.ofEpochMilli(d.aMs)), color = TextLo, fontSize = 11.sp)
            Text(tf("plan_lieu_titre", d.lieu), color = if (d.lieuAutre) Amber else TextHi, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Text(t("plan_heures") + " " + FuseauPlanning.libelle(d.zone, d.deMs), color = TextLo, fontSize = 11.sp)
            if (d.tronque) Text(tf("plan_tronque", PlanningDemo.JOURS_MAX), color = Amber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            avert?.let {
                val couleur = if (d.niveau == FichePlanning.Niveau.VIEUX) Magenta else Amber
                Text("⚠ $it", color = couleur, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().background(couleur.copy(alpha = 0.12f), RoundedCornerShape(8.dp)).padding(8.dp))
            }
            if (l.isEmpty()) Text(tf("plan_aucun_passage", minEl), color = TextLo, fontSize = 12.sp)
            l.take(maxAffiche).forEach { c ->
                val p = c.pass
                Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Row {
                        Text(c.satName, color = TextHi, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text("${Math.round(p.maxElevationDeg)}°", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    }
                    Text(fmtLoc.format(Instant.ofEpochMilli(p.aosEpochMs)).substringBeforeLast(' ') + " " +
                        fmtH.format(Instant.ofEpochMilli(p.aosEpochMs)) + "–" + fmtH.format(Instant.ofEpochMilli(p.losEpochMs)) +
                        " (" + fmtU.format(Instant.ofEpochMilli(p.aosEpochMs)) + "–" + fmtU.format(Instant.ofEpochMilli(p.losEpochMs)) + " UTC)",
                        color = TextLo, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    Text("az ${Math.round(p.aosAzimuthDeg)}° → ${Math.round(p.losAzimuthDeg)}°", color = TextLo, fontSize = 12.sp)
                    PlanningDemo.resumeFrequences(c.emetteurs).forEach { Text(it, color = TextLo, fontSize = 11.sp) }
                    if (c.chevauche.isNotEmpty()) Text(t("plan_chevauche") + " " + c.chevauche.joinToString(", ") {
                        it.satName.substringBefore(" (") + " " + fmtH.format(Instant.ofEpochMilli(it.deMs)) + "–" + fmtH.format(Instant.ofEpochMilli(it.aMs)) },
                        color = Amber, fontSize = 11.sp)
                }
                HorizontalDivider(color = TextLo.copy(alpha = 0.2f))
            }
            if (l.size > maxAffiche) Text(tf("plan_suite", l.size - maxAffiche), color = TextLo, fontSize = 12.sp)
        }
    }
}

/** The PDF sheet and the shares, on one compact line that slides sideways on a narrow phone. */
@Composable
private fun ActionsPlanning(d: FichePlanning.Donnees, ctx: Context) {
    val scope = rememberCoroutineScope()
    val wa = remember(d) { FichePlanning.texteWhatsApp(d) }
    val x = remember(d) { FichePlanning.texteX(d) }
    // The PDF sheet: made on demand (a few seconds for a long window), in the background.
    var occupe by remember(d) { mutableStateOf(false) }
    fun avecPdf(suite: (java.io.File) -> Unit) {
        occupe = true
        scope.launch {
            val f = withContext(Dispatchers.Default) { FichePlanningTelephone.fichier(ctx, d) }
            occupe = false
            if (f == null) Toast.makeText(ctx, t("plan_erreur_pdf"), Toast.LENGTH_LONG).show() else suite(f)
        }
    }
    val pad = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
    val icone = Modifier.size(16.dp)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = !occupe, contentPadding = pad, colors = ButtonDefaults.buttonColors(containerColor = Aurora),
            onClick = { avecPdf { f -> ctx.startActivity(FichePlanningTelephone.intentPdf(ctx, f, wa, t("plan_partage_pdf"))) } }) {
            if (occupe) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = icone)
            else Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = Color.White, modifier = icone)
            Spacer(Modifier.width(4.dp))
            Text(t("plan_pdf") + " · " + t("plan_partager"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
        }
        OutlinedButton(enabled = !occupe, contentPadding = pad, onClick = {
            avecPdf { f ->
                try { ctx.startActivity(FichePlanningTelephone.intentOuvre(ctx, f)) }
                catch (_: ActivityNotFoundException) { Toast.makeText(ctx, t("plan_pas_d_appli"), Toast.LENGTH_LONG).show() }
            }
        }) {
            Icon(Icons.Default.OpenInNew, contentDescription = null, tint = Cyan, modifier = icone)
            Spacer(Modifier.width(4.dp))
            Text(t("plan_ouvrir"), color = Cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
        }
        OutlinedButton(contentPadding = pad, onClick = { ctx.startActivity(FichePlanningTelephone.intentTexte(wa, t("plan_partage_texte"))) }) {
            Icon(Icons.Default.Share, contentDescription = null, tint = Cyan, modifier = icone)
            Spacer(Modifier.width(4.dp))
            Text(t("plan_whatsapp"), color = Cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
        }
        OutlinedButton(contentPadding = pad, onClick = { ctx.startActivity(FichePlanningTelephone.intentTexte(x, t("plan_partage_x"))) }) {
            Text(t("plan_x") + " (${x.length}/280)", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
        }
        OutlinedButton(contentPadding = pad, onClick = {
            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("planning", wa))
            Toast.makeText(ctx, t("plan_copie_ok"), Toast.LENGTH_SHORT).show()
        }) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Cyan, modifier = icone)
            Spacer(Modifier.width(4.dp))
            Text(t("plan_copier"), color = Cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
        }
    }
}
