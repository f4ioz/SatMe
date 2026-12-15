/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import android.content.Context
import android.graphics.Bitmap
import fr.f4ioz.satcombo.data.SatPass
import fr.f4ioz.satcombo.data.SettingsStore
import fr.f4ioz.satcombo.domain.PassPredictor
import fr.f4ioz.satcombo.sstv.ClassementGalerie
import fr.f4ioz.satcombo.sstv.ClassementTelephone
import fr.f4ioz.satcombo.sstv.EvenementSstv
import fr.f4ioz.satcombo.sstv.RapportEvenement
import fr.f4ioz.satcombo.sstv.SerieSstv
import fr.f4ioz.satcombo.sstv.Planche
import fr.f4ioz.satcombo.sstv.PlancheDecor
import fr.f4ioz.satcombo.sstv.PlancheFichier
import fr.f4ioz.satcombo.sstv.PlancheRendu
import fr.f4ioz.satcombo.sstv.SstvHub
import fr.f4ioz.satcombo.sstv.SstvMeta
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * The SSTV sheet on the PC: the routes behind `/c/<token>/planche/…`, under
 * the control desk's code.
 *
 * **The phone keeps everything and draws everything.** The PC shows and
 * moves; the preview it shows and the sheet it downloads are drawn by
 * [PlancheRendu], the very drawing of the phone's screen: one sheet, whichever
 * screen it was made on. The template travels in its own text form
 * ([Planche.ecrit]), read back by [Planche.lit].
 *
 * **Nothing is deleted over the network**, as for the log: a template is
 * created, changed, filled — deleted on the phone only.
 */
object PlancheWeb {

    /** The application, set by the ViewModel. */
    @Volatile var app: Context? = null

    /** A template sent from the PC: a picture, 25 MB at most. */
    const val IMPORT_MAX = 25L * 1024 * 1024

    private fun json(s: String) = ReponseWeb("200 OK", "application/json; charset=utf-8", s.toByteArray(Charsets.UTF_8))
    private val NON = ReponseWeb("404 Not Found", "text/plain", "non".toByteArray())
    private val REFUS = ReponseWeb("400 Bad Request", "application/json", "{\"ok\":false}".toByteArray())

    private fun js(t: String): String = buildString {
        for (ch in t) when {
            ch == '\n' -> append("\\n")
            ch == '"' -> append("\\\"")
            ch == '\\' -> append("\\\\")
            ch < ' ' -> append(' ')
            else -> append(ch)
        }
    }

    fun rangement(ctx: Context) = Planche.Rangement(File(ctx.filesDir, "planches"))

    // The gallery is files on disk: read again at most every few seconds.
    @Volatile private var galerie: List<Pair<File, SstvMeta.SstvShot>> = emptyList()
    @Volatile private var galerieMs = 0L
    private fun galerie(ctx: Context): List<Pair<File, SstvMeta.SstvShot>> {
        if (System.currentTimeMillis() - galerieMs > 5_000L) {
            galerie = runCatching { SstvHub.shots(ctx) }.getOrDefault(emptyList()); galerieMs = System.currentTimeMillis()
        }
        return galerie
    }

    // Small pictures, kept: the gallery and the preview ask for them again and again.
    private val vignettes = object : LinkedHashMap<String, Bitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Bitmap>?) = size > 160
    }
    private fun vignette(f: File, w: Int): Bitmap? = synchronized(vignettes) {
        val cle = f.name + "@" + w
        vignettes[cle] ?: PlancheRendu.charge(f, w)?.also { vignettes[cle] = it }
    }
    @Volatile private var fondCache: Pair<String, Bitmap>? = null
    private fun fondApercu(r: Planche.Rangement, m: Planche.Modele): Bitmap? {
        val f = r.fond(m) ?: return null
        fondCache?.let { (n, b) -> if (n == f.name) return b }
        return PlancheRendu.charge(f, 1600)?.also { fondCache = f.name to it }
    }

    private fun jpeg(b: Bitmap, q: Int = 88): ByteArray =
        ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, q, it) }.toByteArray()

    /** What the texts say: what the PC typed, else what the phone would write. */
    private fun valeurs(ctx: Context, m: Planche.Modele, places: Map<Int, Pair<File, SstvMeta.SstvShot>>,
                        p: (String) -> String): PlancheRendu.Valeurs {
        val reglages = SettingsStore(ctx)
        return PlancheRendu.Valeurs(
            indicatif = p("ind").ifBlank { m.indicatif }.ifBlank { reglages.callsign },
            nom = p("nom").ifBlank { reglages.plancheNom },
            locator = p("loc").ifBlank { m.locator }.ifBlank { Planche.locatorDominant(places.values.map { it.second.locator }).ifBlank { SstvHub.qthLocator } },
            dates = p("dates").ifBlank { m.dates }.ifBlank { Planche.dates(places.values.map { it.second.timeMs }) },
            titre = m.titre.ifBlank { places.values.firstOrNull()?.second?.satName?.let { "$it · SSTV" } ?: "SSTV" })
    }

    /** Each box's picture as drawn: the version chosen for it, Auto the best marked when the sheet takes them (marked so). */
    private fun cases(ctx: Context, m: Planche.Modele): ApiCorrectionSstv.Cases =
        ApiPlancheEvenement.cases(m, galerie(ctx).associateBy { it.first.name }, fr.f4ioz.satcombo.sstv.CorrectionsTelephone.api(ctx))

    private fun places(ctx: Context, m: Planche.Modele): Map<Int, Pair<File, SstvMeta.SstvShot>> = cases(ctx, m).places

    @Volatile private var observateur: Pair<Long, fr.f4ioz.satcombo.data.Observer>? = null
    private fun observateur(ctx: Context): fr.f4ioz.satcombo.data.Observer {
        observateur?.let { (t, o) -> if (System.currentTimeMillis() - t < 60_000L) return o }
        val o = kotlinx.coroutines.runBlocking { fr.f4ioz.satcombo.data.ActivitesTelephone.observateur(ctx) }
        observateur = System.currentTimeMillis() to o
        return o
    }

    /** The sheet [m] drawn as the preview is, [largeur] wide. */
    fun dessine(ctx: Context, r: Planche.Rangement, m: Planche.Modele, largeur: Int): Bitmap {
        val places = places(ctx, m)
        val imgs = places.mapNotNull { (i, x) -> vignette(x.first, 400)?.let { i to (it to x.second) } }.toMap()
        val logo = runCatching { ctx.packageManager.getApplicationIcon(ctx.applicationInfo) }.getOrNull()
        return PlancheRendu.dessine(m, fondApercu(r, m), largeur, imgs, valeurs(ctx, m, places) { "" }, logo,
            PlancheRendu.chargeDecor(r, m, 1800), PlancheRendu.chargeEcussons(r, m, 800))
    }

    /**
     * What the sheet's event, its picker and its report read on the phone
     * (the page served to the PC and the phone's own screen): no autopilot,
     * no station plan — the chain is what the pictures say of their input.
     */
    fun source(ctx: Context): ApiPlancheEvenement.Source = object : ApiPlancheEvenement.Source {
        private val reglages = SettingsStore(ctx)
        override val dossier: File get() = SstvHub.dir(ctx)
        override val classement: ClassementGalerie get() = ClassementTelephone.galerie
        override fun images(): List<SstvMeta.SstvShot> = galerie(ctx).map { it.second }
        override fun evenements(): List<EvenementSstv.Evenement> = EvenementSstv.liste(
            runCatching { fr.f4ioz.satcombo.data.ActivitesTelephone.enLigne(ctx).liste(reglages.reglagesActivites) }.getOrDefault(emptyList()), emptyList())
        private val sats by lazy { fr.f4ioz.satcombo.data.ActivitesTelephone.satellites(ctx) }
        private fun sat(catnum: Int) = sats.firstOrNull { it.catalogNumber == catnum }
        override fun catnumDe(sat: String): Int {
            fun n(s: String) = s.uppercase().replace(Regex("\\(.*?\\)"), "").replace(Regex("[^A-Z0-9]"), "")
            val k = n(sat)
            if (k.isEmpty()) return 0
            if (k == "ISS") return fr.f4ioz.satcombo.domain.ActivitesAVenir.ISS
            return sats.firstOrNull { n(it.name) == k }?.catalogNumber ?: 0
        }
        override fun passes(catnum: Int, deMs: Long, aMs: Long): List<SatPass> {
            val e = sat(catnum)?.takeIf { PassPredictor.elementsUtilisables(it) } ?: return emptyList()
            return runCatching { PassPredictor().upcomingPasses(e, observateur(ctx), deMs, ((aMs - deMs) / 3_600_000L + 1).toInt().coerceIn(1, 24 * 15), 0.0) }
                .getOrDefault(emptyList()).filter { it.aosEpochMs < aMs }
        }
        override fun positions(catnum: Int, ts: List<Long>): List<Pair<Double, Double>>? {
            val e = sat(catnum)?.takeIf { PassPredictor.elementsUtilisables(it) } ?: return null
            return runCatching { PassPredictor().samplePositions(e, observateur(ctx), ts).map { it.azimuthDeg to it.elevationDeg } }.getOrNull()
        }
        override fun epoqueElements(catnum: Int): Long? = sat(catnum)?.epochMs
        override fun elMin(): Double = SerieSstv.elMin(reglages.minElevDeg.toDouble())
        override fun station(): RapportEvenement.Station = RapportEvenement.Station(reglages.callsign, SstvHub.qthLocator, reglages.plancheNom)
        override fun chaine(plan: String): Pair<String, List<List<RapportEvenement.Etape>>> {
            val entrees = images().map { it.entree }.filter { it.isNotBlank() }.distinct()
            val rx = entrees.map { if (it == "sdr") fr.f4ioz.satcombo.i18n.t("rev_entree_sdr") else fr.f4ioz.satcombo.i18n.t("rev_entree_carte") }
                .ifEmpty { listOf(fr.f4ioz.satcombo.i18n.t("rev_entree_inconnue")) }
            return fr.f4ioz.satcombo.i18n.t("rev_chaine_telephone") to listOf(
                listOf(RapportEvenement.Etape(fr.f4ioz.satcombo.i18n.t("rev_antenne"), "—")),
                rx.map { RapportEvenement.Etape(fr.f4ioz.satcombo.i18n.t("rev_entree_inconnue"), it) },
                listOf(RapportEvenement.Etape(fr.f4ioz.satcombo.i18n.t("rev_chaine_telephone"), android.os.Build.MODEL.take(40))))
        }
        override fun planche(m: Planche.Modele): ByteArray? = jpeg(dessine(ctx, rangement(ctx), m, 1600), 86)
        override fun vignette(nom: String): ByteArray? =
            galerie(ctx).firstOrNull { it.first.name == nom }?.first?.let { vignette(it, 360) }?.let { jpeg(it, 84) }
        override fun pdf(r: RapportEvenement.Rapport): ByteArray = fr.f4ioz.satcombo.sstv.RapportPdfTelephone.pdf(r)
        // The app's own icon, drawn small: the report's logo. (No montage here: the report keeps the simple chain.)
        override fun logo(): ByteArray? = runCatching {
            val d = ctx.packageManager.getApplicationIcon(ctx.applicationInfo)
            val b = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 192, 192); d.draw(android.graphics.Canvas(b))
            java.io.ByteArrayOutputStream().also { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it); b.recycle() }.toByteArray()
        }.getOrNull()
        override fun corrections(): ApiCorrectionSstv = fr.f4ioz.satcombo.sstv.CorrectionsTelephone.api(ctx)
        override fun vignetteFichier(f: File): ByteArray? = PlancheRendu.charge(f, 240)?.let { jpeg(it, 84) }
    }

    private fun modele(r: Planche.Rangement, id: String): Planche.Modele? =
        id.takeIf { it.matches(Regex("[A-Za-z0-9_-]{1,40}")) }?.let { i -> r.modeles().firstOrNull { it.id == i } }

    /**
     * One request of the sheet page. [route] is what follows `/planche`;
     * [p] reads a parameter; [corps] reads the body (a template sent).
     */
    fun sert(route: String, methode: String, p: (String) -> String, corps: () -> ByteArray?): ReponseWeb {
        val ctx = app ?: return json("{\"ok\":false,\"raison\":\"pasPret\"}")
        val r = rangement(ctx)
        val chemin = route.substringBefore('?')
        val src = source(ctx)
        return runCatching {
            ApiPlancheEvenement.sert(chemin, p, src, r, this, { modele(r, it) })?.let { return it }
            when (chemin) {
                // The templates, and what the texts say by default.
                "/liste" -> {
                    val reglages = SettingsStore(ctx)
                    json("{\"modeles\":" + r.modeles().joinToString(",", "[", "]") { "{\"id\":\"${js(it.id)}\",\"nom\":\"${js(it.nom)}\",\"ev\":\"${js(it.evenement?.nom.orEmpty())}\",\"n\":${it.images.size}}" } +
                        ",\"indicatif\":\"${js(reglages.callsign)}\",\"nom\":\"${js(reglages.plancheNom)}\"}")
                }

                // A template in its text form, with the size of its background and where the series stands.
                "/modele" -> {
                    val m = modele(r, p("id"))?.let { ApiPlancheEvenement.assure(it, src, r, this) } ?: return NON
                    val fond = r.fond(m)
                    val ratio = fond?.let { f ->
                        val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        android.graphics.BitmapFactory.decodeFile(f.absolutePath, o)
                        if (o.outHeight > 0) o.outWidth.toFloat() / o.outHeight else null
                    } ?: m.ratio
                    val parNom = galerie(ctx).map { it.first.name }.toSet()
                    val (recues, manquent) = Planche.suivi(m) { it in parNom }
                    val c = cases(ctx, m)
                    val v = valeurs(ctx, m, c.places) { "" }
                    json("{\"texte\":\"${js(Planche.ecrit(m))}\",\"ratio\":$ratio," +
                        "\"fond\":${fond != null},\"recues\":$recues,\"manquent\":${manquent.joinToString(",", "[", "]")}," +
                        "\"locator\":\"${js(v.locator)}\",\"dates\":\"${js(v.dates)}\",\"titre\":\"${js(v.titre)}\"," +
                        "\"replis\":${c.replis.joinToString(",", "[", "]")}}")
                }

                // The template changed on the PC, saved as is (its background stays the one it has).
                "/enregistre" -> {
                    if (methode != "POST") return REFUS
                    val avant = modele(r, p("id")) ?: return NON
                    val lu = corps()?.toString(Charsets.UTF_8)?.let { Planche.lit(avant.id, it) } ?: return REFUS
                    val m = lu.copy(fond = avant.fond, nom = lu.nom.take(60).ifBlank { avant.nom },
                        cases = lu.cases.take(60).map { it.bornee() },
                        textes = lu.textes.take(Planche.TEXTES_MAX).map { it.copy(zone = it.zone.bornee(), libre = it.libre.take(200)) },
                        titre = lu.titre.take(120),
                        images = lu.images.filterKeys { it in lu.cases.indices.take(60) },
                        origine = lu.origine.take(60).map { it.bornee() }, textesOrigine = lu.textesOrigine.take(20))
                        .let { Planche.decorVerifie(it) { n -> r.fichier(n) != null } }
                    synchronized(this) { r.enregistre(m); r.nettoie() }
                    if (p("nom_station").isNotBlank()) SettingsStore(ctx).plancheNom = p("nom_station").take(60)
                    json("{\"ok\":true}")
                }

                // A sheet deleted (asked on the page first): its file, its background and patches no other uses — never an SSTV picture.
                "/supprime" -> {
                    if (methode != "POST") return REFUS
                    val m = modele(r, p("id")) ?: return NON
                    synchronized(this) { r.supprime(m) }
                    json("{\"ok\":true}")
                }

                // A new template, generic.
                "/nouveau" -> {
                    val n = r.modeles().size + 1
                    val nom = fr.f4ioz.satcombo.i18n.tf("planche_nom_modele", n)
                    val m = when (p("type")) {
                        "tour" -> Planche.genereTour(r.nouvelId(), nom)
                        // « Affiche ISS »: the NASA picture, the chrome title, the glowing frames, in one click.
                        "affiche" -> fr.f4ioz.satcombo.sstv.PlancheTitres.genereAffiche(r.nouvelId(),
                            fr.f4ioz.satcombo.i18n.tf("planche_nom_affiche", r.modeles().size + 1),
                            fr.f4ioz.satcombo.sstv.PlancheTitres.Infos(serie = fr.f4ioz.satcombo.i18n.t("planche_titre_serie_mot")))
                        "bandeau", "bandeau2" -> Planche.genereBandeau(r.nouvelId(), nom,
                            listOf("planche_t_indicatif", "planche_t_nom", "planche_t_locator", "planche_t_dates").map { fr.f4ioz.satcombo.i18n.t(it) },
                            if (p("type") == "bandeau2") 1 else 0)
                        else -> Planche.genereGrille(r.nouvelId(), nom)
                    }
                    synchronized(this) { r.enregistre(m) }
                    json("{\"ok\":true,\"id\":\"${m.id}\"}")
                }

                // A template sent from the PC (an ARISS series): kept, its boxes and frames found.
                "/importe" -> {
                    if (methode != "POST") return REFUS
                    val octets = corps() ?: return REFUS
                    if (PlancheFichier.estZip(octets)) return importeModele(r, octets)
                    val b = android.graphics.BitmapFactory.decodeByteArray(octets, 0, octets.size) ?: return REFUS
                    val grand = if (b.width > 4000) Bitmap.createScaledBitmap(b, 4000, (4000f * b.height / b.width).toInt(), true) else b
                    val id = r.nouvelId()
                    val nomFond = "fond_$id.jpg"
                    File(r.dossier, nomFond).outputStream().use { grand.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                    val w = 600; val h = (600f * grand.height / grand.width).toInt().coerceAtLeast(1)
                    val petit = Bitmap.createScaledBitmap(grand, w, h, true)
                    val px = IntArray(w * h); petit.getPixels(px, 0, w, 0, 0, w, h)
                    val nom = p("nom").take(60).ifBlank { fr.f4ioz.satcombo.i18n.tf("planche_nom_modele", r.modeles().size + 1) }
                    val m = Planche.genereImporte(id, nom, nomFond, grand.width.toFloat() / grand.height,
                        Planche.detecteCases(px, w, h), Planche.detecteCadresTexte(px, w, h))
                    synchronized(this) { r.enregistre(m) }
                    json("{\"ok\":true,\"id\":\"$id\",\"cases\":${m.cases.size}}")
                }

                // The template as one file, to give to another station: no picture received, the callsign a field unless [indicatif].
                "/modele-exporte" -> {
                    val m = modele(r, p("id")) ?: return NON
                    val f = PlancheFichier.exporte(m, r, { PlancheRendu.ecussonDetoure(it) },
                        SettingsStore(ctx).callsign.takeIf { p("indicatif") == "1" })
                    ReponseWeb("200 OK", "application/zip", f,
                        "Content-Disposition: attachment; filename=\"${PlancheFichier.nomFichier(m)}\"\r\nCache-Control: no-store\r\n")
                }

                // A template file (.satme-planche) sent from the PC: a new template, never over another one.
                "/modele-importe" -> {
                    if (methode != "POST") return REFUS
                    importeModele(r, corps() ?: return REFUS)
                }

                // The boxes filled in order of reception, from the pictures shown (one satellite, or all),
                // one copy of each slide; [n]: the sheet fitted to that many pictures (0: the template's boxes).
                "/remplit", "/nombre" -> {
                    val m = modele(r, p("id")) ?: return NON
                    // The pictures shown: the sheet's event's (unless « all »), or one satellite's.
                    val noms = ApiPlancheEvenement.images(m, src, p("sat"), p("tous") == "1").map { it.fileName }.toHashSet()
                    val l = galerie(ctx).filter { it.second.fileName in noms }
                    // The gallery sorted: one copy of each slide, the best marked.
                    val sig = fr.f4ioz.satcombo.sstv.ClassementTelephone.signatures(ctx, PlancheRendu.signatures(l.map { it.first }))
                    // « Note minimale »: judged on the mark a box shows (its slide's processed versions when the sheet takes them).
                    val auto = ApiPlancheEvenement.noteAuto(m.takeIf { it.noteMin > 0 }, src)
                    val n = if (chemin == "/remplit") Planche.remplit(m, l.map { it.second }, sig, auto)
                        else Planche.avecNombre(m, p("n").toIntOrNull()?.coerceIn(0, Planche.nombreMax(m)) ?: 0, l.map { it.second }, sig, auto)
                    synchronized(this) { r.enregistre(n) }
                    json("{\"ok\":true,\"cases\":${n.cases.size}}")
                }

                // A picture put on a fitted sheet, or taken off it.
                "/bascule" -> {
                    val m = modele(r, p("id")) ?: return NON
                    val f = galerie(ctx).firstOrNull { it.first.name == p("f") }?.first?.name ?: return NON
                    val n = Planche.bascule(m, f)
                    synchronized(this) { r.enregistre(n) }
                    json("{\"ok\":${n != m || f !in Planche.choisies(m)},\"cases\":${n.cases.size}}")
                }

                // The built-in backgrounds, to choose one.
                "/decors" -> json(PlancheDecor.INTEGRES.joinToString(",", "[", "]") {
                    "{\"id\":\"${js(it.id)}\",\"nom\":\"${js(fr.f4ioz.satcombo.i18n.t(it.cle))}\",\"nasa\":${it.ressource != null}}"
                })

                // A background small: a built-in one, or the picture chosen for a sheet.
                "/decor-vignette" -> {
                    val d = p("d")
                    val w = p("w").toIntOrNull()?.coerceIn(80, 600) ?: 240
                    val b = PlancheDecor.integre(d)?.let { PlancheRendu.apercuDecor(it, w) }
                        ?: r.fichier(d)?.takeIf { d.startsWith("decor_") }?.let { f -> PlancheRendu.charge(f, w) } ?: return NON
                    ReponseWeb("200 OK", "image/jpeg", jpeg(b, 85), "Cache-Control: max-age=3600\r\n")
                }

                // A picture of one's own as the background: kept (3000 pixels at most), fitted to the sheet when drawn.
                "/decor" -> {
                    if (methode != "POST") return REFUS
                    val m = modele(r, p("id")) ?: return NON
                    val nom = r.nouveauNom("decor", "jpg")
                    val octets = corps() ?: return REFUS
                    if (!PlancheRendu.gardeDecor({ octets.inputStream() }, File(r.dossier, nom))) return REFUS
                    synchronized(this) { r.enregistre(m.copy(decor = nom)); r.nettoie() }
                    json("{\"ok\":true,\"decor\":\"$nom\"}")
                }

                // A patch: kept as PNG (its transparency, if it has one), put near the middle of the sheet.
                "/ecusson" -> {
                    if (methode != "POST") return REFUS
                    val m = modele(r, p("id")) ?: return NON
                    if (m.ecussons.size >= Planche.ECUSSONS_MAX) return json("{\"ok\":false,\"raison\":\"plein\"}")
                    val nom = r.nouveauNom("ecusson", "png")
                    val octets = corps() ?: return REFUS
                    val (w, h) = PlancheRendu.gardeEcusson({ octets.inputStream() }, File(r.dossier, nom)) ?: return REFUS
                    val n = Planche.ajouteEcusson(m, nom, w, h)
                    synchronized(this) { r.enregistre(n) }
                    json("{\"ok\":true,\"n\":${n.ecussons.size}}")
                }

                // A picture of the gallery, small (only one of the gallery: never another file).
                "/vignette" -> {
                    val f = galerie(ctx).firstOrNull { it.first.name == p("f") }?.first ?: return NON
                    val b = vignette(f, p("w").toIntOrNull()?.coerceIn(80, 800) ?: 320) ?: return NON
                    ReponseWeb("200 OK", "image/jpeg", jpeg(b, 85), "Cache-Control: max-age=3600\r\n")
                }

                // The sheet as the phone draws it: the preview (light), or the sheet itself to download.
                "/apercu", "/exporte" -> {
                    val m = modele(r, p("id")) ?: return NON
                    val places = places(ctx, m)
                    val v = valeurs(ctx, m, places, p)
                    val logo = runCatching { ctx.packageManager.getApplicationIcon(ctx.applicationInfo) }.getOrNull()
                    if (chemin == "/apercu") {
                        val imgs = places.mapNotNull { (i, x) -> vignette(x.first, 400)?.let { i to (it to x.second) } }.toMap()
                        val b = PlancheRendu.dessine(m, fondApercu(r, m), p("w").toIntOrNull()?.coerceIn(400, 1800) ?: 1400, imgs, v, logo,
                            PlancheRendu.chargeDecor(r, m, 1800), PlancheRendu.chargeEcussons(r, m, 800))
                        ReponseWeb("200 OK", "image/jpeg", jpeg(b), "Cache-Control: no-store\r\n")
                    } else {
                        val fond = r.fond(m)?.let { PlancheRendu.charge(it, 4000) }
                        val imgs = places.mapNotNull { (i, x) -> PlancheRendu.charge(x.first, 2000)?.let { i to (it to x.second) } }.toMap()
                        val b = PlancheRendu.dessine(m, fond, fond?.width ?: 2400, imgs, v, logo,
                            PlancheRendu.chargeDecor(r, m, 4000), PlancheRendu.chargeEcussons(r, m, 1600))
                        val sat = imgs.values.firstOrNull()?.second?.satName?.replace(Regex("[^A-Za-z0-9-]"), "-") ?: "SSTV"
                        val jour = Planche.jourFichier(v.dates)
                        val png = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                        ReponseWeb("200 OK", "image/png", png,
                            "Content-Disposition: attachment; filename=\"SatMe_Planche_${sat}_$jour.png\"\r\n")
                    }
                }

                else -> NON
            }
        }.getOrElse { json("{\"ok\":false,\"raison\":\"${js(it.javaClass.simpleName)}\"}") }
    }

    /** A template file made a new template: its id, name and boxes; or why it was refused. */
    private fun importeModele(r: Planche.Rangement, octets: ByteArray): ReponseWeb = try {
        val m = synchronized(this) { PlancheFichier.importe(octets, r) }
        json("{\"ok\":true,\"id\":\"${m.id}\",\"nom\":\"${js(m.nom)}\",\"cases\":${m.cases.size}}")
    } catch (e: PlancheFichier.Refus) { json("{\"ok\":false,\"raison\":\"${e.raison}\"}") }
}
