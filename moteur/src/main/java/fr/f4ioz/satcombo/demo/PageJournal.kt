/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

import fr.f4ioz.satcombo.i18n.I18n
import fr.f4ioz.satcombo.i18n.t

/**
 * The pass journal, on the PC screen: the passes kept, one replayed large —
 * the sky, the moment (time, angles, RX frequency, S-meter, the SSTV picture
 * arriving), a long timeline to click, drag and zoom, the sound — and what
 * the phone makes of it downloaded straight onto the PC.
 *
 * **The browser only replays.** The sky it draws is a reading of the pass
 * (its points, its marks); the pictures, videos, GIFs and sounds are made by
 * the phone ([JournalWeb]), the same as from its Share tab.
 *
 * **Nothing from outside**: no library, no map tile fetched by the PC.
 *
 * **One editor for one pass or several** (a session groups passes; an opened
 * pass is a session of one): one replay, one set of options, the same files.
 * The sky and the map show the passes one after the other, the globe all of
 * them; the moment, the timeline, the sound, the SSTV pictures' versions and
 * the report's panels are the pass shown's; the files' frame (16:9 or a
 * phone's 9:16) and the pictures placed with the mouse or a finger are the
 * same for one pass or several, and so are the station's files (SatMe-PC:
 * `/fabrique-session`; the phone's page keeps its `/fabrique`).
 */
object PageJournal {

    private val CLES = listOf(
        "pj_titre", "pj_sous", "pj_tous", "pj_aucun", "pj_choisir", "pj_duree", "pj_lecture", "pj_pause", "pj_vitesse",
        "pj_sans_son", "pj_frise_aide", "pj_selection", "pj_effacer", "pj_moments", "pj_aucun_moment", "pj_choisir_morceau",
        "pj_fabriquer", "pj_de_quoi_sel", "pj_de_quoi_tout", "pj_titre_extrait", "pj_son", "pj_video", "pj_gif", "pj_image",
        "pj_paquet", "pj_paquet_qsos", "pj_vue", "pj_vue_ciel", "pj_vue_carte", "pj_en_cours", "pj_pret", "pj_telecharger", "pj_echec",
        "pj_sons", "pj_qso", "pj_aprs", "pj_via_iss", "pj_sstv", "pj_signet", "pj_activite", "pj_smetre", "pj_reconstitue",
        "pj_planche", "pj_rapport", "pj_onglet_rejeu", "pj_onglet_fabriquer", "pj_accelere", "pj_avant", "pj_apres", "pj_activite_opt",
        "pj_afficher", "pj_aff_sstv", "pj_aff_fiche", "pj_aff_encart", "pj_aff_encart_cumul", "pj_aff_casc", "pj_aff_ftcarte", "pj_aff_lia", "pj_aff_tabft", "pj_lia_titre", "pj_lia_ouvrir", "pj_lia_contacts", "pj_lia_cq", "pj_lia_debut", "pj_lia_fin", "pj_lia_duree", "pj_lia_a", "pj_lia_b", "pj_lia_km", "pj_lia_mode", "pj_lia_etapes", "pj_lia_complet", "pj_lia_station", "pj_lia_appels", "pj_lia_repondus", "pj_lia_csv", "pj_lia_copier", "pj_lia_vide", "pj_lia_montee", "pj_lia_descente", "pj_lia_fermer", "pj_lia_cotes", "pj_lia_aide", "pj_lia_orig_passage", "pj_lia_orig_jour", "pj_lia_orig_carnet", "pj_lia_images", "pj_tabimg", "pj_tabimg_une", "pj_tabimg_clair", "pj_ftc_mode", "pj_ftc_ind", "pj_ftc_loc", "pj_ftc_deux", "pj_casc_titre", "pj_casc_attente", "pj_casc_aucune", "pj_encart_titre", "pj_encart_vide", "pj_encart_remet", "pj_aff_smetre", "pj_aff_freq", "pj_aff_locator", "pj_resolution",
        "pj_res_xs", "pj_res_m", "pj_res_hd", "pj_ouverture", "pj_recap", "pj_avec_son", "pj_accelere_video",
        "pj_options_aide", "pj_accelere_actif", "pj_format", "pj_format_portrait", "pj_format_paysage", "pw_code", "pw_entrer", "pw_code_faux", "pw_hors_ligne", "pw_pupitre",
        "pj_doppler", "pj_n_bouton", "pj_n_rs", "pj_n_rr", "pj_n_note", "pj_n_carnet", "pj_n_sat_inconnu", "pj_n_mode_auto", "pj_n_dernier", "pj_n_titre", "pj_n_aide", "pj_n_sat", "pj_n_passage", "pj_n_autre", "pj_n_aucun", "pj_n_aos", "pj_n_los", "pj_n_creer", "pj_n_refus", "pj_n_trop_gros", "pj_n_indicatif", "pj_n_onglet", "pj_n_contact", "pj_n_son", "pj_n_images", "pj_n_mode", "pj_n_envoyer", "pj_n_envoi", "pj_n_fait", "pj_n_call", "pj_n_loc",
        "pj_sstv_cadre", "pj_sstv_cadre_aide", "pj_sstv_auto", "pj_sstv_auto_aide", "pj_n_echec", "pj_supprimer", "pj_supprimer_q",
        "pj_sstv_titre", "pj_sstv_defaut", "pj_v_auto", "pj_v_recue", "pj_v_corrigee", "pj_v_fusion", "pj_v_passage", "pj_v_note",
        "pj_creer_fusion", "pj_fusion_en_cours", "pj_reunir", "pj_reunir_aide", "pj_reunion_en_cours", "pj_marque_traitees", "pj_marque_aide", "pj_repli", "pj_sstv_aucune", "pj_sstv_aide",
        "pj_el_titre", "pj_el_aide", "pj_el_incruste", "pj_el_carte", "pj_el_absent", "pj_el_plan", "pj_el_plan_auto",
        "pj_el_evenement", "pj_el_sans_evenement", "pj_el_simple",
        "pj_vue_globe", "pj_globe_aide", "pj_cam_poursuite", "pj_cam_station", "pj_cam_ensemble", "pj_cam_satellite",
        "pj_session", "pj_session_aide", "pj_s_titre", "pj_s_sat", "pj_s_de", "pj_s_a", "pj_s_images", "pj_s_animer", "pj_s_chargement", "pj_s_aucun", "pj_s_resume", "pj_s_mode_passages", "pj_s_mode_continu", "pj_s_passage", "pj_s_recues", "pj_s_evenement", "pj_s_frise", "pj_villes", "pj_v_toutes", "pj_v_capitales", "pj_v_aucune", "pj_e_nom", "pj_e_drapeau", "pj_e_nomdrapeau", "pj_detail", "pj_d_0", "pj_d_1", "pj_d_2", "pj_globe_deplacer", "pj_s_vignettes", "pj_s_video_titre", "pj_s_video", "pj_s_sans_ffmpeg", "pj_s_entre_pause", "pj_s_entre_vite", "pj_police", "pj_s_aos_dans", "pj_s_apres_los", "pj_s_v_hors", "pj_s_v_passage", "pj_s_v_image",
        "pj_s_zoom_hors", "pj_s_zoom_passage", "pj_s_zoom_aide", "pj_s_autres", "pj_s_autres_aide", "pj_s_taches", "pj_s_son_aide", "pj_son_accelere", "pj_son_accelere_aide", "pj_son_titre", "pj_s_sans_son",
        "pj_onglet_options", "pj_marges", "pj_marge_avant", "pj_marge_apres", "pj_vitesses", "pj_vitesses_aide", "pj_accel_titre",
        "pj_mq_titre", "pj_mq_debut", "pj_mq_fin", "pj_mq_aide", "pj_mq_defaut", "pj_mq_avant", "pj_mq_pendant", "pj_mq_apres", "pj_mq_decale",
        "pj_sil_ici", "pj_sil_curseur", "pj_sil_n", "pj_sil_v", "pj_sil_auto_prends", "pj_sil_auto_rends", "pj_sil_auto_aide", "pj_sil_aide_bouton",
        "pj_sil_titre", "pj_sil_dessiner", "pj_sil_arret", "pj_sil_aide", "pj_sil_coupe", "pj_sil_garde", "pj_sil_debut", "pj_sil_fin", "pj_sil_aucune", "pj_sil_supprimer",
        "pj_att_case", "pj_att_niveau", "pj_att_aide",
        "pj_in_trio", "pj_in_style_trio", "pj_in_bulle", "pj_in_bulle_dialogue", "pj_in_bulle_titre", "pj_in_bulle_libre", "pj_in_texte",
        "pj_in_titre", "pj_in_aucune", "pj_in_gamma", "pj_in_kepler", "pj_in_doppler", "pj_in_entree", "pj_in_satellite", "pj_in_radio", "pj_in_court", "pj_in_moyen", "pj_in_long", "pj_in_outro", "pj_in_apercu", "pj_in_arret", "pj_in_aide",
        "pj_mf_titre", "pj_mf_promo", "pj_mf_simple", "pj_mf_complet", "pj_mf_aide", "pj_mf_fondu", "pj_musia_absent", "pj_musia_titre", "pj_musia_style", "pj_musia_duree", "pj_musia_generer", "pj_musia_annuler", "pj_musia_nom", "pj_musia_cours", "pj_musia_fini", "pj_musia_echec", "pj_musia_annule", "pj_musia_occupe", "pj_musia_biblio", "pj_musia_vide", "pj_musia_utiliser", "pj_musia_supprimer", "pj_musia_supprimer_q", "pj_musia_credit_case", "pj_musia_credit", "pj_musia_aide", "pj_musia_film", "pj_musia_film_main", "pj_musia_st_spatial", "pj_musia_st_cinematique", "pj_musia_st_documentaire", "pj_musia_st_generique", "pj_musia_st_fin", "pj_musia_st_retro",
        "pj_mus_titre", "pj_mus_case", "pj_mus_choisir", "pj_mus_retirer", "pj_mus_niveau", "pj_mus_duck", "pj_mus_parole", "pj_mus_aide", "pj_mus_aucune", "pj_mus_pas_son",
        "pj_st_sens", "pj_st_sens_aide", "pj_st_net", "pj_st_net_aide", "pj_st_langue", "pj_st_langue_auto", "pj_st_langue_tout",
        "pj_st_titre", "pj_st_case", "pj_st_orig", "pj_st_trad", "pj_st_police", "pj_st_police_defaut", "pj_st_taille", "pj_st_gras", "pj_st_italique", "pj_st_couleur", "pj_st_contour", "pj_st_ombre", "pj_st_fond", "pj_st_align", "pj_st_gauche", "pj_st_centre", "pj_st_droite", "pj_st_largeur", "pj_st_fondu", "pj_st_modeles", "pj_st_classique", "pj_st_discret", "pj_st_promo", "pj_st_enregistrer", "pj_st_supprimer", "pj_st_nom", "pj_st_decalage", "pj_st_caler", "pj_st_passe", "pj_st_passe_nb", "pj_st_passe_n", "pj_st_exemple_passe", "pj_st_caler_aide", "pj_st_exemple_orig", "pj_st_exemple_trad", "pj_st_deplace", "pj_st_afficher", "pj_st_traduire", "pj_st_epel", "pj_st_ecrire", "pj_st_prets", "pj_st_rien", "pj_st_aide", "pj_st_pas_moteur", "pj_st_occupe", "pj_st_pas_son", "pj_st_echec", "pj_st_cours",
        "pj_logo_titre", "pj_logo_case", "pj_logo_choisir", "pj_logo_retirer", "pj_logo_taille", "pj_logo_opacite", "pj_logo_aide", "pj_logo_pas_image", "pj_logo_aucun", "pj_logo_sans_contour", "pj_logo_rogner", "pj_logo_fond", "pj_logo_tol", "pj_logo_pipette", "pj_logo_pipette_aide", "pj_logo_original", "pj_logo_apercu",
        "pj_st_lignes", "pj_txt_titre", "pj_txt_ajouter", "pj_txt_defaut", "pj_txt_taille", "pj_txt_couleur", "pj_txt_bande", "pj_txt_retirer", "pj_txt_aide", "pj_txt_blanc", "pj_txt_jaune", "pj_txt_cyan", "pj_txt_champ",
        "pj_accel_aide", "pj_accel_vitesse", "pj_duree_video", "pj_duree_cartes", "pj_duree_bilan", "pj_frise_legende", "pj_vitesse_aide",
        "pj_s_passages", "pj_s_ouvrir", "pj_s_autour", "pj_s_mode", "pj_exp_unique", "pj_exp_plusieurs", "pj_s_mode_seul",
        "pj_ft_titre", "pj_ft_aide", "pj_ft_visibilite", "pj_ft_ordre", "pj_ft_bas", "pj_ft_haut", "pj_ft_aucun", "pj_ft_redecoder",
        "pj_ft_redecode_aide", "pj_ft_trouves", "pj_ft_en_cours", "pj_ft_n", "pj_ft_cadre_aide", "pj_ft_defaut", "pj_ft_afficher",
        "pj_ft_deux", "pj_num_titre", "pj_num_aide", "pj_num_chercher", "pj_num_chercher_aide", "pj_num_aucune", "pj_num_decoder",
        "pj_num_salves", "pj_num_rien", "pj_num_trouves", "pj_num_publier", "pj_num_publier_aide",
        "pj_cu_tout", "pj_cu_tout_aide", "pj_cu_aide", "pj_cu_n", "pj_cu_aucun", "pj_cu_num", "pj_cu_num_long", "pj_cu_tlm_long", "pj_cu_phonie", "pj_cu_u_images", "pj_cu_u_messages", "pj_cu_u_zones", "pj_cu_u_trames", "pj_cu_u_phonie", "pj_cu_u_cw", "pj_cu_u_datv",
        "pj_cu_voix", "pj_cu_voix_long", "pj_cu_u_voix", "pj_voix_titre", "pj_voix_aide", "pj_voix_paquets", "pj_voix_manquants",
        "pj_voix_transcrire", "pj_voix_transcrire_aide", "pj_voix_trad", "pj_voix_trad_tout", "pj_voix_trad_aide", "pj_voix_trad_en_cours", "pj_voix_trad_moteur", "pj_voix_trad_occupe", "pj_voix_trad_langue", "pj_voix_trad_deja", "pj_voix_trad_echec", "pj_voix_en_cours", "pj_voix_rien", "pj_voix_c2",
        "pj_g_titre", "pj_g_aide", "pj_g_ssdv", "pj_g_ssdv_aide", "pj_g_paquets", "pj_g_estime", "pj_g_passages", "pj_g_ici", "pj_g_complete",
        "pj_g_relire", "pj_g_relire_aide", "pj_g_relecture", "pj_g_relu", "pj_g_voix", "pj_g_bbs", "pj_g_bbs_vide", "pj_g_horloge",
        "pj_g_trames", "pj_g_serie", "pj_g_jours",
        "pj_g_onglet", "pj_g_onglet_aide", "pj_g_d_titre", "pj_g_d_aide", "pj_g_c_trames", "pj_g_c_types", "pj_g_c_paquets", "pj_g_c_nouveaux",
        "pj_g_c_voix", "pj_g_c_debit", "pj_g_agrandir", "pj_g_entiere", "pj_g_instant", "pj_g_legende_img", "pj_g_attente", "pj_g_champ",
        "pj_g_courbe", "pj_g_aucune", "pj_g_ecouter", "pj_g_pas_transcrit", "pj_g_frise", "pj_g_fermer", "pj_g_voir", "pj_g_loupe_aide")

    private fun js(s: String): String = buildString {
        for (ch in s) when {
            ch == '"' -> append("\\\"")
            ch == '\\' -> append("\\\\")
            ch == '<' -> append("\\u003c")
            ch < ' ' -> append(' ')
            else -> append(ch)
        }
    }

    /** The page in the app's language (keys without their prefix in the page). */
    fun html(): String = HTML
        .replace("/*T*/", (CLES + PageJournalAudio.CLES).joinToString(",") { "\"${it.substring(3)}\":\"${js(t(it))}\"" })
        .replace("lang=\"fr\"", "lang=\"${if (I18n.current() == fr.f4ioz.satcombo.i18n.Lang.EN) "en" else "fr"}\"")

    private val HTML = """
<!doctype html>
<html lang="fr">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>SatMe — journal</title>
<style>
  :root { --fond:#0B1016; --carte:#131C24; --bord:#22303B; --cyan:#3FE0C8; --ambre:#FFB454; --rose:#E5484D;
          --gris:#9AA7B4; --clair:#E8F0F7; --qso:#FF4FA3; --aprs:#4C8DFF; --iss:#FFC21A; --sstv:#FF8A1F; --signet:#B98CFF; }
  * { box-sizing:border-box; }
  body { margin:0; background:var(--fond); color:var(--clair); font-size:13px; font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif; }
  header { display:flex; gap:12px; align-items:center; flex-wrap:wrap; padding:7px 14px; border-bottom:1px solid var(--bord); }
  h1 { font-size:16px; margin:0; }
  /* Long titles go on several lines: nothing cut, nothing overflowing. */
  h1, .entete .s, .p .s, .titre-bloc, .panneau h3, .panneau summary { white-space:normal; overflow-wrap:anywhere; min-width:0; }
  a { color:var(--cyan); }
  input, select, button { font-size:13px; font-family:inherit; border-radius:7px; border:1px solid var(--bord);
         background:#0E1720; color:var(--clair); padding:5px 8px; }
  input[type=number] { width:64px; }
  button { cursor:pointer; font-weight:600; }
  button.primaire { background:var(--cyan); color:#06131A; border:none; }
  button.discret { color:var(--cyan); }
  button.actif { background:var(--cyan); color:#06131A; border-color:var(--cyan); }
  .corps { display:grid; grid-template-columns:250px minmax(0,1fr); gap:10px; padding:8px 14px; }
  @media (max-width:950px) { .corps { grid-template-columns:1fr; } }
  .liste { background:var(--carte); border:1px solid var(--bord); border-radius:10px; padding:6px; max-height:calc(100vh - 62px); overflow:auto; }
  .p { padding:6px 8px; border-radius:7px; cursor:pointer; border:1px solid transparent; }
  .p:hover { background:#18232D; }
  .p.actif { border-color:var(--cyan); background:#13262A; }
  .p .s { font-weight:700; } .p .d { color:var(--gris); font-size:11px; }
  .p .bilan-rx.mieux { color:#3FD37A; } .p .bilan-rx.moins { color:#FFB454; }
  .p .m { font-size:11px; margin-top:1px; display:flex; gap:7px; flex-wrap:wrap; }
  .p .m .note { font-size:18px; line-height:12px; color:var(--cyan); font-weight:700; }
  .pastille { display:inline-block; width:8px; height:8px; border-radius:50%; margin-right:3px; vertical-align:middle; }
  /* What a pass holds (SatMe-PC's « c »): a coloured badge per kind, its count in the tooltip and after its name. */
  .colonne { display:flex; flex-direction:column; gap:6px; min-width:0; }
  .filtres { background:var(--carte); border:1px solid var(--bord); border-radius:10px; padding:5px 6px; display:flex; flex-wrap:wrap; gap:4px; align-items:center; }
  .filtres:empty { display:none; }
  .filtres button { font-size:11px; padding:1px 7px; border-radius:10px; line-height:15px; }
  .filtres .puce { border:1px solid var(--c); color:var(--c); background:transparent; }
  .filtres .puce.on { background:var(--c); color:#06131A; }
  .filtres .puce.vide { opacity:.45; }
  .filtres .n { color:var(--gris); font-size:11px; margin-left:auto; white-space:nowrap; }
  .cu { display:inline-block; font-size:10px; font-weight:700; line-height:14px; padding:0 5px; border-radius:7px; background:var(--c); color:#06131A; white-space:nowrap; }
  .cu i { font-style:normal; font-weight:500; opacity:.75; margin-left:3px; }
  .cu.creux, .filtres .puce.creux:not(.on) { background:transparent; color:var(--c); box-shadow:inset 0 0 0 1px var(--c); border-style:dashed; }
  .vue { background:var(--carte); border:1px solid var(--bord); border-radius:10px; padding:8px 10px; min-width:0; }
  .entete { display:flex; gap:10px; align-items:baseline; flex-wrap:wrap; }
  .entete .s { font-size:18px; font-weight:800; }
  .entete .d { color:var(--gris); font-size:12px; flex:1; }
  .deux { margin-top:6px; }
  .cote { margin-top:8px; }
  .ecran { position:relative; height:calc(100vh - 335px); min-height:240px; background:#0E1720; border-radius:8px; overflow:hidden; }
  /* On a computer's screen the whole page fits it, nothing to scroll: the replay
     takes the height left, the lists scroll in their own column. */
  @media (min-width:1200px) and (min-height:560px) {
    /* 26 px: the status bar fixed at the bottom (body's padding). */
    #page { height:calc(100vh - 26px); display:flex; flex-direction:column; overflow:hidden; }
    #page > header { flex:none; }
    .corps { flex:1; min-height:0; }
    .liste { max-height:none; min-height:0; }
    .colonne { min-height:0; } .colonne .liste { flex:1; }
    .vue { min-height:0; display:flex; flex-direction:column; overflow-y:auto; }
    #sZone { flex:1; min-height:0; display:flex; flex-direction:column; }
    .deux { flex:1; min-height:0; display:grid; grid-template-columns:minmax(0,1fr) 380px; gap:10px; }
    .gauche { display:flex; flex-direction:column; min-height:0; }
    .gauche .ecran { flex:1; height:auto; min-height:200px; }
    .cote { margin-top:0; display:flex; flex-direction:column; min-height:0; }
    .cote .onglets { flex-wrap:wrap; }
    .cote .panneau { flex:1; min-height:0; overflow:auto; }
    .cote .moment { align-self:stretch; }
    .cote .mo { flex-wrap:wrap; }
    .cote .mo .x { flex:1 1 150px; }
    #imageMoment { max-height:30vh; object-fit:contain; }
  }
  #ciel { position:absolute; inset:0; width:100%; height:100%; }
  #carte { position:absolute; inset:0; width:100%; height:100%; cursor:grab; display:none; }
  #globe { position:absolute; inset:0; width:100%; height:100%; cursor:grab; display:none; touch-action:none; }
  .globe-choix { position:absolute; right:8px; top:8px; z-index:4; display:none; gap:4px; }
  .globe-choix select { font-size:12px; padding:2px 4px; }
  .globe-choix { flex-wrap:wrap; justify-content:flex-end; max-width:60%; }
  @font-face { font-family:Drapeaux; src:url(api/police-drapeaux) format('woff2'); unicode-range:U+1F1E6-1F1FF; font-display:swap; }
  /* Several passes: chosen by satellite and dates above the editor, their strip, the pictures as they come */
  .session-f { display:flex; gap:8px; align-items:center; flex-wrap:wrap; margin:2px 0 8px; }
  .session-f input[type=date] { padding:3px 6px; }
  #sCarte { position:absolute; left:50%; top:50%; transform:translate(-50%,-50%); z-index:4; display:none; pointer-events:none; text-align:center; max-width:86%;
    background:rgba(10,15,24,.9); border:2px solid #00E5FF; border-radius:14px; padding:12px 22px; font-size:calc(14px * var(--police, 1)); line-height:1.5; }
  #sCarte b { display:block; font-size:1.7em; } #sCarte .sat { color:#00E5FF; font-weight:700; } #sCarte .sstv { color:var(--sstv); font-weight:700; }
  #sCarte.mosaique { width:86%; max-height:86%; overflow:hidden; border-color:var(--bord); }
  #sCarte .grille { display:flex; flex-wrap:wrap; gap:6px; justify-content:center; margin-top:6px; }
  #sCarte figure { margin:0; width:var(--l, 120px); display:flex; flex-direction:column; align-items:center; justify-content:flex-end; }
  #sCarte .grille img { max-width:min(100%, calc(var(--n, 320px) * 1.5)); max-height:calc(var(--l, 120px) * .8); object-fit:contain; outline:1px solid var(--sstv); }
  #sCarte.bilan { left:0; top:0; right:0; bottom:0; transform:none; max-width:none; padding:0; border:0; border-radius:0; background:#0A0F18; }
  #sCarte.bilan img { width:100%; height:100%; object-fit:contain; display:block; }
  #sCarte figcaption { font-size:11px; color:var(--gris); }
  .s-curseur { display:flex; align-items:center; gap:6px; font-size:12px; color:var(--gris); }
  .s-curseur input { width:120px; }
  .s-autres { margin:6px 0; font-size:12px; } .s-autres summary { cursor:pointer; color:var(--clair); } .s-autres .colonnes label { white-space:nowrap; }
  #sFrise { width:100%; height:26px; display:block; margin-top:6px; cursor:pointer; background:#0E1720; border-radius:6px; }
  #sGalerie { display:flex; gap:6px; overflow-x:auto; padding:6px 0 0; flex:none; }
  #sGalerie figure { margin:0; flex:none; text-align:center; animation:arrive .6s ease-out; }
  #sGalerie img { height:56px; border-radius:4px; border:1px solid var(--bord); display:block; }
  #sGalerie figcaption { font-size:10px; color:var(--gris); }
  @keyframes arrive { from { transform:scale(.4); opacity:0; } to { transform:none; opacity:1; } }
  /* The file's frame over the replay (PC): its view clear, the rest dimmed, its caption below. */
  #cadreF { position:absolute; inset:0; pointer-events:none; z-index:1; }
  #cadreF .vueF { position:absolute; outline:2px dashed var(--cyan); box-shadow:0 0 0 9999px rgba(5,10,16,.62); }
  #cadreF .legF { position:absolute; background:#0A0F18; border-top:1px solid #22303B; padding:6px 10px; overflow:hidden; }
  #cadreF .legF b { display:block; font-size:15px; color:#fff; }
  #cadreF .legF span { font-size:11px; color:#A0AFC3; }
  #cadreF .legF.col { display:flex; justify-content:space-between; align-items:center; gap:10px; }
  #cadreF .legF.col span, #cadreF .legF .dr span { display:block; }
  #cadreF .legF .dr { text-align:right; }
  #cadreF .fmtF { position:absolute; right:8px; top:8px; font-size:11px; color:var(--cyan); background:rgba(5,10,16,.8); padding:2px 6px; border-radius:5px; }
  /* The SSTV picture where the video puts it: dragged, resized by its corner or the wheel. */
  #cadreSstv { position:absolute; z-index:3; display:none; cursor:move; touch-action:none; user-select:none; }
  #cadreSstv.possible.vu, .ecran:hover #cadreSstv.possible, #cadreSstv.possible.prise { display:block; }
  #cadreSstv img { position:absolute; inset:0; width:100%; height:100%; display:none; outline:2px solid var(--sstv); pointer-events:none; }
  #cadreSstv.vu img { display:block; }
  #cadreSstv .vide { position:absolute; inset:0; border:2px dashed var(--sstv); background:rgba(255,138,31,.12); color:var(--sstv);
    display:flex; flex-direction:column; align-items:center; justify-content:center; gap:3px; text-align:center; padding:6px; font-size:11px; pointer-events:none; }
  #cadreSstv .vide b { font-size:13px; }
  #cadreSstv.vu .vide { display:none; }
  #cadreSstv:hover, #cadreSstv.prise { outline:1px solid rgba(255,255,255,.75); outline-offset:2px; }
  #cadreSstv .poignee { position:absolute; right:0; bottom:0; width:16px; height:16px; background:var(--sstv); border:2px solid #0B1016; border-radius:3px; cursor:nwse-resize; display:none; }
  .ecran:hover #cadreSstv .poignee, #cadreSstv.prise .poignee { display:block; }
  #cadreSstv .auto { position:absolute; left:4px; top:4px; font-size:11px; padding:1px 7px; background:rgba(5,10,16,.85); display:none; }
  #cadreSstv.manuel:hover .auto { display:block; }
  /* The contacts box over the replay (option): dragged where one wants, the contacts listed as the time reaches them, a star twinkling on the newest. */
  #encartContacts { position:absolute; z-index:4; display:none; min-width:170px; max-width:270px; max-height:72%; overflow:hidden; cursor:move; touch-action:none; user-select:none;
    background:rgba(5,10,16,.84); border:1px solid rgba(255,255,255,.2); border-radius:10px; padding:6px 10px 7px; font-size:12px; box-shadow:0 4px 16px rgba(0,0,0,.5); }
  #encartContacts.on { display:block; }
  #encartContacts .ec-t { display:flex; align-items:center; gap:6px; font-weight:700; color:var(--qso); margin-bottom:3px; }
  #encartContacts .ec-t button { margin-left:auto; padding:0 6px; font-size:11px; line-height:16px; }
  #encartContacts .ec-l { display:flex; flex-direction:column; max-height:260px; overflow:hidden; }
  #encartContacts .ec-v { color:var(--gris); padding:2px 0; }
  .ec-ligne { display:flex; gap:7px; align-items:baseline; padding:3px 0; border-top:1px solid rgba(255,255,255,.09); font-variant-numeric:tabular-nums; }
  .ec-ligne b { color:#fff; } .ec-ligne .m { color:var(--gris); font-size:11px; flex:1; min-width:0; overflow:hidden; text-overflow:ellipsis; white-space:nowrap; } .ec-ligne .h { color:var(--gris); font-size:10px; }
  .ec-ligne.neuf { background:linear-gradient(90deg, rgba(255,79,163,.28), transparent); animation:ec-arrive .55s ease-out; }
  @keyframes ec-arrive { from { transform:translateX(-14px); opacity:0; } to { transform:none; opacity:1; } }
  .ec-etoile { position:relative; display:inline-block; width:22px; height:16px; flex:none; }
  .ec-etoile i { position:absolute; font-style:normal; color:#FFD166; text-shadow:0 0 7px #FFD166; animation:ec-scintille 1.2s ease-in-out infinite; }
  .ec-etoile i:nth-child(1) { left:0; top:-1px; font-size:15px; } .ec-etoile i:nth-child(2) { left:13px; top:-3px; font-size:8px; animation-delay:.4s; } .ec-etoile i:nth-child(3) { left:11px; top:7px; font-size:7px; animation-delay:.8s; }
  @keyframes ec-scintille { 0%, 100% { opacity:.2; transform:scale(.55) rotate(0deg); } 50% { opacity:1; transform:scale(1.2) rotate(40deg); } }
  /* The FT4/FT8 waterfall of the recording over the replay (SatMe-PC, option): dragged, sized by its corner, the callsigns written on it. */
  #cadreCasc { position:absolute; z-index:3; display:none; cursor:move; touch-action:none; user-select:none; background:#05070D; border:1px solid rgba(63,224,200,.5); border-radius:8px; overflow:hidden; }
  #cadreCasc.on { display:block; }
  #logoApercu { position:absolute; z-index:3; display:none; cursor:move; touch-action:none; user-select:none; -webkit-user-drag:none; outline:1px dashed rgba(63,224,200,.55); }
  #logoApercu.on { display:block; }
  #logoApercu.sc { outline:none; }
  #txtCouche { position:absolute; inset:0; z-index:3; pointer-events:none; overflow:hidden; }
  .txtFilm { position:absolute; display:none; max-width:90%; text-align:center; font-weight:700; line-height:1.2; padding:.35em; border-radius:.5em; cursor:move; touch-action:none; user-select:none; pointer-events:auto; white-space:pre-wrap; overflow-wrap:anywhere; outline:1px dashed rgba(63,224,200,.55); }
  .txtFilm.on { display:block; }
  .txtFilm.band { background:rgba(0,0,0,.59); }
  .txtFilm:not(.band) { text-shadow:0 0 2px #000,0 0 2px #000,0 0 3px #000; }
  .txt-ligne { border:1px solid rgba(255,255,255,.15); border-radius:8px; padding:6px; margin:6px 0; }
  .txt-ligne textarea { width:100%; box-sizing:border-box; min-height:3.2em; }
  .logo-damier { display:inline-block; max-width:100%; line-height:0; border:1px solid rgba(255,255,255,.2); background-color:#888; background-image:linear-gradient(45deg,#bbb 25%,transparent 25%,transparent 75%,#bbb 75%),linear-gradient(45deg,#bbb 25%,transparent 25%,transparent 75%,#bbb 75%); background-size:16px 16px; background-position:0 0,8px 8px; }
  .logo-damier img { max-width:100%; max-height:140px; }
  .stz { position:absolute; z-index:4; display:none; cursor:move; touch-action:none; user-select:none; box-sizing:border-box; white-space:pre-wrap; overflow-wrap:break-word; line-height:1.2; }
  .stz.on { display:block; }
  .stzp { cursor:default; pointer-events:none; background:none !important; padding:0 !important; }
  .stzp > div { box-sizing:border-box; white-space:pre-wrap; overflow-wrap:break-word; line-height:1.2; margin-top:2px; }
  .stz-zone { border:1px solid var(--bord); border-radius:8px; padding:4px 8px; margin:4px 0; }
  .stz-zone summary { cursor:pointer; font-weight:600; }
  #cadreCasc .cc-t { position:absolute; left:6px; top:3px; z-index:1; font-size:11px; font-weight:700; color:#3FE0C8; text-shadow:0 0 4px #000; pointer-events:none; }
  #cadreCasc canvas { position:absolute; inset:0; width:100%; height:100%; display:block; pointer-events:none; }
  #cadreCasc .poignee { position:absolute; right:0; bottom:0; width:14px; height:14px; background:var(--cyan); border:2px solid #0B1016; border-radius:3px; cursor:nwse-resize; display:none; z-index:2; }
  #cadreCasc:hover .poignee { display:block; }
  /* The report's panels laid over the video (Make tab): dragged, resized by their corner or the wheel, as the SSTV picture. */
  .cadreEl { position:absolute; z-index:2; cursor:move; touch-action:none; user-select:none; }
  .cadreEl img { position:absolute; inset:0; width:100%; height:100%; pointer-events:none; }
  .cadreEl:hover, .cadreEl.prise { outline:1px solid rgba(255,255,255,.75); outline-offset:2px; }
  .cadreEl .poignee { position:absolute; right:0; bottom:0; width:14px; height:14px; background:var(--cyan); border:2px solid #0B1016; border-radius:3px; cursor:nwse-resize; display:none; }
  .cadreEl:hover .poignee, .cadreEl.prise .poignee { display:block; }
  .cadreEl .auto { position:absolute; left:3px; top:3px; font-size:10px; padding:1px 6px; background:rgba(5,10,16,.85); display:none; }
  .cadreEl.manuel:hover .auto { display:block; }
  .versions .vi { display:flex; gap:8px; align-items:center; padding:3px 0; flex-wrap:wrap; }
  .versions .vi img { width:64px; height:48px; object-fit:cover; border-radius:4px; background:#18232D; }
  .versions .vi .x { color:var(--gris); font-size:11px; }
  .versions .vi select { max-width:15em; }
  .bloc { border-top:1px solid var(--bord); margin-top:8px; padding-top:6px; }
  .bascule { position:absolute; left:8px; top:8px; display:flex; gap:4px; z-index:4; }
  .attrib { position:absolute; right:4px; bottom:2px; font-size:10px; color:#333; background:rgba(255,255,255,.7); padding:0 4px; display:none; }
  .moment { align-self:start; background:#0E1720; border:1px solid var(--bord); border-radius:8px; padding:9px; }
  .heure { font-family:ui-monospace,Consolas,monospace; font-size:24px; font-weight:700; }
  .val { font-family:ui-monospace,Consolas,monospace; font-size:13px; margin-top:2px; }
  .smetre { display:flex; gap:2px; height:14px; margin-top:6px; }
  .smetre i { flex:1; background:rgba(235,240,245,.18); border-radius:1px; }
  .smetre i.on { background:#EBF0F5; } .smetre i.r { background:rgba(255,70,60,.25); } .smetre i.r.on { background:#FF463C; }
  .smetre i.pic { background:#FFDC5A; }
  .graduation { position:relative; height:12px; font-size:9px; color:var(--gris); margin-top:2px; }
  .graduation span { position:absolute; transform:translateX(-50%); }
  .graduation span.r { color:#FF6A60; }
  #lectureS { font-family:ui-monospace,Consolas,monospace; font-size:13px; font-weight:700; margin-top:4px; }
  #imageMoment { width:100%; margin-top:6px; border-radius:5px; display:none; }
  #carteMoment { margin-top:6px; font-size:12px; }
  #carteMoment .nom { color:var(--gris); }
  #genesisMoment { margin-top:6px; font-size:12px; }
  #genesisMoment img { display:block; max-width:100%; max-height:16vh; object-fit:contain; border-radius:5px; margin-top:4px; }
  #genesisMoment .gv { color:#C3F25C; font-weight:600; }
  .tlmG { width:100%; border-collapse:collapse; font-size:11px; margin:2px 0 6px; }
  .tlmG td { padding:1px 4px; border-bottom:1px solid rgba(255,255,255,.06); vertical-align:top; }
  .tlmG td.v { text-align:right; font-family:ui-monospace,Consolas,monospace; white-space:nowrap; }
  .bandeG { display:flex; height:7px; border-radius:3px; overflow:hidden; margin:3px 0; background:#2A323C; }
  .bandeG i { display:block; height:100%; }
  /* « Données du passage » (SatMe-PC): over the replay's view, everything the satellite sent; only its frames scroll. */
  .onglets button.donnees { border-color:#7FD0FF; color:#7FD0FF; }
  .onglets button.donnees.actif { background:#7FD0FF; color:#06131A; }
  .bascule button.donnees { border-color:#7FD0FF; color:#7FD0FF; }
  .bascule button.donnees.actif { background:#7FD0FF; color:#06131A; }
  #vueDonnees { position:absolute; inset:0; z-index:6; display:none; flex-direction:column; gap:6px; background:#0B1219; padding:8px 10px; }
  #vueDonnees .dTete { display:flex; gap:8px; align-items:baseline; flex-wrap:wrap; flex:none; padding-right:4px; }
  #vueDonnees .dTete b { font-size:15px; }
  #vueDonnees .dTete .fermer { margin-left:auto; }
  .puceD { display:inline-block; font-size:11px; font-weight:700; padding:1px 7px; border-radius:9px; background:#18232D; border:1px solid var(--bord); white-space:nowrap; }
  .puceD.tlm { color:#7FD0FF; border-color:#2B5A72; } .puceD.ssdv { color:#FF8A1F; border-color:#6A4320; } .puceD.voix { color:#C3F25C; border-color:#4B5E22; }
  #vueDonnees .dCorps { flex:1; min-height:0; display:grid; grid-template-columns:minmax(0,1fr) minmax(0,1.15fr); gap:10px; }
  #vueDonnees .dCol { min-height:0; overflow:auto; display:flex; flex-direction:column; gap:8px; padding-right:2px; }
  @media (max-width:950px) { #vueDonnees .dCorps { grid-template-columns:1fr; overflow:auto; } #vueDonnees .dCol { overflow:visible; } }
  .dCarte { background:#0E1720; border:1px solid var(--bord); border-radius:8px; padding:7px 8px; }
  .dCarte h4 { margin:0 0 4px; font-size:12px; display:flex; gap:6px; align-items:baseline; flex-wrap:wrap; }
  .dCarte h4 span { color:var(--gris); font-weight:500; font-size:11px; }
  .dImg { display:block; width:100%; max-height:42vh; object-fit:contain; background:#05090D; border-radius:5px; cursor:zoom-in; }
  .dTab { overflow-x:auto; }
  .tlmT { border-collapse:collapse; font-size:11px; }
  .tlmT th, .tlmT td { padding:1px 6px; border-bottom:1px solid rgba(255,255,255,.06); white-space:nowrap; }
  .tlmT th { color:var(--gris); font-weight:600; cursor:pointer; font-family:ui-monospace,Consolas,monospace; }
  .tlmT td.v { text-align:right; font-family:ui-monospace,Consolas,monospace; }
  .tlmT td.l, .tlmT th.l { position:sticky; left:0; background:#0E1720; text-align:left; cursor:default; font-family:inherit; white-space:normal; min-width:9em; }
  .tlmT .ici { background:rgba(127,208,255,.13); color:#EAF6FF; }
  .tlmT td.c { padding:0 4px; }
  .voixD { display:flex; gap:8px; align-items:flex-start; padding:3px 0; border-bottom:1px solid rgba(255,255,255,.05); }
  .voixD .tx { flex:1; font-size:12px; } .voixD .tx q { color:#C3F25C; } .voixD .tx .aide { margin:1px 0 0; }
  .voixD.ici { background:rgba(195,242,92,.08); border-radius:5px; }
  #loupe { position:fixed; inset:0; z-index:50; background:rgba(3,6,10,.92); display:none; flex-direction:column; align-items:center; justify-content:center; gap:8px; cursor:zoom-out; padding:16px; }
  #loupe img { width:min(100%, calc((100vh - 90px) * 4 / 3)); height:auto; max-height:calc(100vh - 90px); object-fit:contain; image-rendering:auto; box-shadow:0 0 0 1px #2A3440; }
  #loupe div { color:#CFE0EE; font-size:13px; text-align:center; }
  .commandes { display:flex; gap:6px; align-items:center; flex-wrap:wrap; margin-top:6px; }
  #frise { width:100%; height:86px; display:block; margin-top:5px; background:#0E1720; border-radius:7px; cursor:crosshair; }
  .aide { color:var(--gris); font-size:11px; margin:3px 0; }
  .onglets { display:flex; gap:6px; margin-top:8px; }
  .panneau { background:#0E1720; border:1px solid var(--bord); border-radius:8px; padding:8px 10px; margin-top:6px; }
  .mo { display:flex; gap:8px; align-items:center; padding:3px 4px; border-radius:6px; cursor:pointer; }
  .mo:hover { background:#18232D; }
  .mo.actif { background:#13262A; }
  .titre-bloc { font-weight:700; color:var(--clair); margin:8px 0 2px; }
  .titre-bloc:first-child { margin-top:0; }
  .panneau .colonnes label.rangee { flex-wrap:nowrap; align-items:flex-start; }
  .mo .h { font-family:ui-monospace,Consolas,monospace; color:var(--gris); }
  .mo .t { font-weight:700; } .mo .x { color:var(--gris); font-size:11px; flex:1; }
  .mo img { width:52px; height:39px; object-fit:cover; border-radius:4px; }
  .rangee { display:flex; gap:8px; flex-wrap:wrap; align-items:center; margin:4px 0; }
  .colonnes { display:grid; grid-template-columns:1fr 1fr; gap:4px 18px; }
  @media (max-width:900px) { .colonnes { grid-template-columns:1fr; } }
  progress { width:100%; }
  #porte { max-width:420px; margin:60px auto; background:var(--carte); border:1px solid var(--bord); border-radius:14px; padding:22px; }
  #porte input { font-size:28px; letter-spacing:6px; width:100%; text-align:center; }
  .cache { display:none !important; }
${PageJournalFt.CSS}
${PageJournalAudio.CSS}
${MoteursIaJs.CSS}${MessagesJs.STYLE}
</style>
<body>
<div id="porte" class="cache">
  <h1 id="tPorte"></h1><p class="aide" id="tCode"></p>
  <input id="code" inputmode="numeric" maxlength="6" autocomplete="off">
  <div class="rangee"><button class="primaire" id="entrer"></button><span id="porteMsg"></span></div>
</div>
<div id="page" class="cache">
<header>
  <h1 id="tTitre"></h1>
  <a id="lienPupitre"></a><a id="lienPlanche"></a>
  <select id="filtre"></select>
  <button class="discret" id="bNouveau"></button>
  <span class="aide" id="tSous"></span>
  <span id="message" style="color:var(--ambre)"></span>
</header>
<div class="corps">
  <div class="colonne"><div class="filtres" id="filtres"></div><div class="liste" id="liste"></div></div>
  <div class="vue" id="vue"><p class="aide" id="tChoisir"></p></div>
</div>
</div>
<audio id="son" preload="auto"></audio>
<script>${MessagesJs.SCRIPT}
const T = {/*T*/};
// The globe's routes are the station's: under the journal's base.
window.SATME_RACINE = location.pathname.replace(/\/journal\/?.*/, '') + '/';
const GLOBE_MONDE = ${GlobeDonnees.json()};
${OrbitesJs.JS}
${MoteursIaJs.JS}
${ChronologieJs.CODE}
function tf(k) { let s = T[k] || k; for (let i = 1; i < arguments.length; i++) s = s.split('{' + (i - 1) + '}').join(arguments[i]); return s; }
function g(id) { return document.getElementById(id); }
function el(tag, attrs, kids) {
  const e = document.createElement(tag);
  for (const k in (attrs || {})) { if (k === 'text') e.textContent = attrs[k]; else if (k.startsWith('on')) e.addEventListener(k.slice(2), attrs[k]); else e.setAttribute(k, attrs[k]); }
  (kids || []).forEach(c => e.appendChild(c));
  return e;
}
const SVG = 'http://www.w3.org/2000/svg';
function sv(tag, attrs) { const e = document.createElementNS(SVG, tag); for (const k in attrs) e.setAttribute(k, attrs[k]); return e; }
const base = location.pathname.replace(/\/journal\/?$/, '');
let cle = localStorage.getItem('satme-cle') || '';
function url(r, p) { const q = new URLSearchParams(p || {}); q.set('cle', cle); return base + '/journal' + r + '?' + q.toString(); }
async function lire(r, p) {
  let x;
  try { x = await fetch(url(r, p)); } catch (e) { g('message').textContent = T.hors_ligne; throw e; }
  if (x.status === 403) { porte(); throw 'session'; }
  return x.json();
}
function porte() { localStorage.removeItem('satme-cle'); cle = ''; g('page').classList.add('cache'); g('porte').classList.remove('cache'); g('code').focus(); }
async function entrer() {
  const j = await (await fetch(base + '/entrer?code=' + encodeURIComponent(g('code').value))).json();
  if (j.ok) { cle = j.cle; localStorage.setItem('satme-cle', cle); demarre(); } else g('porteMsg').textContent = T.code_faux;
}

// ------------------------------------------------------------ the page's options (kept in this browser)
// Only what was changed here is kept (OM); the rest follows the station's journal settings (OD), read at each opening:
// a setting changed there reaches this page unless it was changed here.
let O = {}, OD = {}, OM = {};
function chargeOptions(defauts) {
  OD = Object.assign({ vue: 'ciel', accelere: false, rapide: 10, avant: 10, apres: 30, surActivite: true, sstv: true, fiches: true,
    smetre: true, freq: true, locator: true, res: 'M', ouverture: true, recap: true, avecSon: true, paquetQsos: false, format: 'paysage', vignettes: true,
    entre: 10, transition: 1.6, police: 1, vHors: 1000, vPassage: 20, vImage: 3, zHors: .9, zPassage: 1.8, autres: [], tachesAutres: false,
    mAvant: .5, mApres: .5, mode: 'passages', dureeBilan: 7, sonAccelere: true,
    encart: false, encartCumul: true, encartX: .02, encartY: .06,
    st: false, stSens: 50, stPasseOn: true, stPasse: 2, stTrad: true, stEpel: true, stNet: true, stLangue: 'auto', stz: ST_DEF, fondu: false, intro: '', introStyle: 'entree', introS: 3, introBulle: 'dialogue', introTexte: '', outro: false, att: false, attN: 70, mus: false, musN: 25, musDuck: true, musParole: true, musCredit: true, musStyle: 'spatial', musDuree: 30, logo: false, logoX: .97, logoY: .04, logoL: .14, logoO: .85, logoSC: false, logoRogner: false, logoFond: false, logoTol: 20, logoPip: '', textes: [],
    cascFt: false, cascX: .02, cascY: .38, cascL: .46, cascH: .58, ftCarte: false, ftCarteMode: 'indicatif', ftLiens: false, tabFt: false, tabUne: false, tabClair: false });
  for (const k in defauts) if (defauts[k] !== undefined) OD[k] = defauts[k];
  OM = {};
  try {
    const l = localStorage.getItem('satme-journal-choix');
    if (l) OM = JSON.parse(l) || {};
    else {
      // The page's older way kept every option: of those, only what differs from the station's now is taken as a choice.
      const v = JSON.parse(localStorage.getItem('satme-journal') || '{}');
      for (const k in v) if (k in OD && v[k] !== OD[k] && !(k in defauts)) OM[k] = v[k];
    }
  } catch (e) {}
  // The PC's « téléphone » format is a phone's whole screen (9:16), in place of the phone app's 3:4 it once was.
  if (OM.format === 'portrait') OM.format = 'telephone';
  O = Object.assign({}, OD, OM);
}
function garde() {
  for (const k in O) { if (O[k] === OD[k]) delete OM[k]; else OM[k] = O[k]; }
  try { localStorage.setItem('satme-journal-choix', JSON.stringify(OM)); localStorage.removeItem('satme-journal'); } catch (e) {}
  chronoAJour();
}

// ------------------------------------------------------------ times
let utc = true;
function p2(n) { return String(n).padStart(2, '0'); }
function hms(t) { const d = new Date(t); return utc ? p2(d.getUTCHours()) + ':' + p2(d.getUTCMinutes()) + ':' + p2(d.getUTCSeconds()) : p2(d.getHours()) + ':' + p2(d.getMinutes()) + ':' + p2(d.getSeconds()); }
function jour(t) { const d = new Date(t); return utc ? p2(d.getUTCDate()) + '/' + p2(d.getUTCMonth() + 1) + '/' + d.getUTCFullYear() + ' ' + p2(d.getUTCHours()) + ':' + p2(d.getUTCMinutes()) + 'Z' : d.toLocaleDateString() + ' ' + p2(d.getHours()) + ':' + p2(d.getMinutes()); }
function mmss(ms) { const s = Math.round(Math.abs(ms) / 1000); return Math.floor(s / 60) + ':' + p2(s % 60); }
function duree(ms) { const s = Math.round(ms / 1000); return Math.floor(s / 60) + ' min ' + p2(s % 60); }
const COUL = { QSO: 'var(--qso)', APRS: 'var(--aprs)', ISS: 'var(--iss)', SSTV: 'var(--sstv)', SIGNET: 'var(--signet)' };
const COULHEX = { QSO: '#FF4FA3', APRS: '#4C8DFF', ISS: '#FFC21A', SSTV: '#FF8A1F', SIGNET: '#B98CFF' };
function couleur(m) { return m.k === 'APRS' && m.iss ? 'ISS' : m.k; }

// ------------------------------------------------------------ the list
let passages = [], filtre = '', fiches = {}, segments = [];
async function demarre() {
  g('porte').classList.add('cache'); g('page').classList.remove('cache');
  const [l, r] = await Promise.all([lire('/liste'), lire('/reglages')]);
  utc = l.utc; passages = l.passages;
  cadreSstv = lisCadre(r.cadreSstv); tailleSstv = r.tailleSstv || 0;
  chargeOptions({ accelere: r.accelere, rapide: r.rapide, avant: r.avant, apres: r.apres, surActivite: r.surActivite, sstv: r.sstv,
    fiches: r.fiches, smetre: r.smetre, freq: r.freq, locator: r.locator, res: r.res, ouverture: r.ouverture, recap: r.recap, paquetQsos: r.paquetQsos });
  if (window.SATME_PC) { logoRecharge(); musCharge(); musIaCharge(); }
  const sats = [...new Set(passages.map(p => p.sat))].sort();
  const f = g('filtre'); f.innerHTML = '';
  f.appendChild(el('option', { value: '', text: T.tous })); sats.forEach(s => f.appendChild(el('option', { value: s, text: s })));
  f.value = filtre;
  dessineListe();
}
// ------------------------------------------------------------ what a pass holds: badges and the filter
// The kinds (ContenuPassage on the station): colour, name on the badge, name in full, the count's words. The violet is
// the timeline's digital zones'; « Num. » (digital not read) is drawn hollow, as a hint rather than a decode.
const CONTENUS = {
  SSTV: ['#FF8A1F', 'SSTV', 'SSTV', 'cu_u_images'], SSDV: ['#FFD166', 'SSDV', 'SSDV / Geoscan', 'cu_u_images'],
  FT8: ['#8C6BFF', 'FT8', 'FT8', 'cu_u_messages'], FT4: ['#D58BFF', 'FT4', 'FT4', 'cu_u_messages'],
  NUM: ['#9D6BFF', T.cu_num, T.cu_num_long, 'cu_u_zones', true], APRS: ['#4C8DFF', 'APRS', 'APRS', 'cu_u_trames'],
  TLM: ['#2EC4B6', 'TLM', T.cu_tlm_long, 'cu_u_trames'], PHONIE: ['#7CE38B', T.cu_phonie, T.cu_phonie, 'cu_u_phonie'],
  VOIX: ['#C3F25C', T.cu_voix, T.cu_voix_long, 'cu_u_voix'],
  CW: ['#C9D4DE', 'CW', 'CW', 'cu_u_cw'], DATV: ['#E5484D', 'DATV', 'DATV', 'cu_u_datv'] };
/** A pass's kinds and counts: the station's summary, else (the phone's list) what its counts say. */
function contenu(p) { return p.c || { SSTV: p.i || 0, APRS: p.r || 0 }; }
function cuTitre(k, n) { const c = CONTENUS[k]; return c[2] + ' · ' + tf(c[3], n); }
// The kinds ticked, kept in this browser: none, every pass.
let types = [];
try { types = (JSON.parse(localStorage.getItem('satme-journal-types') || '[]') || []).filter(k => k in CONTENUS); } catch (e) { types = []; }
function gardeTypes() { try { localStorage.setItem('satme-journal-types', JSON.stringify(types)); } catch (e) {} }
function retenu(p) { if (!types.length) return true; const c = contenu(p); return types.some(k => (c[k] || 0) > 0); }
function dessineFiltres(l, n) {
  const f = g('filtres'); f.innerHTML = '';
  const nb = {}; l.forEach(p => { const c = contenu(p); for (const k in c) if (c[k] > 0) nb[k] = (nb[k] || 0) + 1; });
  // The kinds some pass holds, and those ticked (even when none of these passes holds them, to untick them).
  const ks = Object.keys(CONTENUS).filter(k => nb[k] || types.includes(k));
  if (!ks.length) return;
  f.appendChild(el('button', { class: 'discret' + (types.length ? '' : ' actif'), text: T.cu_tout, title: T.cu_tout_aide,
    onclick: () => { types = []; gardeTypes(); dessineListe(); } }));
  ks.forEach(k => {
    const c = CONTENUS[k], on = types.includes(k);
    f.appendChild(el('button', { class: 'puce' + (on ? ' on' : '') + (c[4] ? ' creux' : '') + (nb[k] ? '' : ' vide'), style: '--c:' + c[0],
      text: c[1], title: c[2] + ' — ' + tf('cu_n', nb[k] || 0, l.length) + '\n' + T.cu_aide, 'aria-pressed': on ? 'true' : 'false',
      onclick: () => { types = on ? types.filter(x => x !== k) : types.concat([k]); gardeTypes(); dessineListe(); } }));
  });
  f.appendChild(el('span', { class: 'n', text: tf('cu_n', n, l.length) }));
}
function dessineListe() {
  const d = g('liste'); d.innerHTML = '';
  const ls = passages.filter(p => !filtre || p.sat === filtre), l = ls.filter(retenu);
  dessineFiltres(ls, l.length);
  if (!l.length) { d.appendChild(el('p', { class: 'aide', text: ls.length ? T.cu_aucun : T.aucun })); return; }
  l.forEach(p => {
    const m = el('div', { class: 'm' });
    const tag = (k, n, lib) => { if (n) m.appendChild(el('span', {}, [el('span', { class: 'pastille', style: 'background:' + COUL[k] }), document.createTextNode(n + ' ' + lib)])); };
    // The sound: a note big enough to see at a glance in the list.
    if (p.son) m.appendChild(el('span', { class: 'note', text: '♪', title: T.sons }));
    tag('QSO', p.q, T.qso); tag('SIGNET', p.s, '⚑');
    const c = contenu(p);
    Object.keys(CONTENUS).forEach(k => { const n = c[k] || 0; if (n > 0) m.appendChild(el('span', { class: 'cu' + (CONTENUS[k][4] ? ' creux' : ''),
      style: '--c:' + CONTENUS[k][0], title: cuTitre(k, n) }, [document.createTextNode(CONTENUS[k][1]), el('i', { text: String(n) })])); });
    if (p.sm) m.appendChild(el('span', { text: T.smetre }));
    if (p.rec) m.appendChild(el('span', { style: 'color:var(--gris)', text: T.reconstitue }));
    d.appendChild(el('div', { class: 'p' + (P && P.id === p.id ? ' actif' : ''), onclick: () => ouvre(p.id) }, [
      el('div', { class: 's', text: p.sat }),
      el('div', { class: 'd', text: jour(p.de) + ' · ' + tf('duree', duree(p.a - p.de), p.el) }), m,
      // SatMe-PC: the pass's reception in a line (signal, time heard, against this satellite's usual passes); the whole in the tooltip.
      p.b ? el('div', { class: 'd bilan-rx ' + (p.bv || ''), text: ({ mieux: '▲ ', moins: '▼ ' }[p.bv] || '') + p.b, title: p.bt || '' }) : null].filter(Boolean)));
  });
}

// ------------------------------------------------------------ the editor: one pass or several, the same
/*
 * One editor whatever the passes: S holds them (one when a pass is opened, several for a session) and how they
 * play; P is the one shown (its sky, map, moment, timeline, sound, pictures' versions, report). The time t runs over
 * them all: each from its margin before the AOS to its margin after the LOS, one after the other.
 */
let S = null, P = null, editions = 0;
let t = 0, joue = false, vitesse = 1, vue0 = 0, vue1 = 1, sel = null, activite = [], onglet = 'moments';
// SatMe-PC: the video's timeline (« /chronologie », [ChronologieJs]) the preview plays: [tau] seconds into its passes' part.
let C = null, Ccle = '', tau = 0, chronoN = 0, chronoMin = 0;
function ouvre(id) { return ouvreEditeur([id]); }
/**
 * The editor on the passes [ids], in [o.zone] (the session's, under its form) or the page's view; [o.recharge]: the
 * same passes read again (a contact, a sound added; one taken out), kept where they were ([o.t]).
 */
async function ouvreEditeur(ids, o) {
  o = o || {};
  arrete();
  const z = o.zone || g('vue'), vieux = o.recharge ? S : null;
  if (!vieux) { ajoutFait = ''; deQuoi = 'tout'; sel = null; ftMsg = ''; }
  ftCle = '';
  if (ids.length > 1) { z.innerHTML = ''; z.appendChild(el('div', { class: 'aide', id: 'chargement' })); }
  const ps = [];
  for (let k = 0; k < ids.length; k++) {
    if (g('chargement')) g('chargement').textContent = tf('s_chargement', k + 1, ids.length);
    try { const q = await lire('/passage', { id: ids[k] }); utc = q.utc; ps.push(q); } catch (x) {}
  }
  if (!ps.length) { if (ids.length > 1) z.textContent = T.s_aucun; return; }
  ps.sort((a, b) => a.de - b.de);
  // A pass of a GENESIS satellite opened: its data shown first (what the operator comes for).
  if (!o.recharge && ps.length === 1 && ps[0].genesis && (ps[0].genesis.tlm.length || ps[0].genesis.ssdv.length) && onglet === 'moments') onglet = 'donnees';
  // On the PC, each satellite's elements (it is seen coming before the AOS on the globe) and the companions to choose from.
  if (window.SATME_PC) { for (const q of ps) q.tle = await elementsDe(q.sat); await favorisStation(); }
  C = null; Ccle = '';
  S = { ps: ps, ids: ps.map(q => q.id), sat: ps[0].sat, i: 0, segs: [], trans: 0, mode: O.mode === 'continu' ? 'continu' : 'passages',
    titre: vieux ? vieux.titre : '', vues: 0, fiches: {}, zone: z, version: ++editions };
  P = null; fiches = S.fiches;
  // The marks of all the passes, each once (a picture or a contact tied to two passes close together).
  const vus = new Set(); S.marques = [];
  ps.forEach(q => q.marques.forEach(m => { m.pid = q.id; const k = m.k + '|' + (m.f || m.t) + '|' + m.de; if (!vus.has(k)) { vus.add(k); S.marques.push(m); } }));
  S.images = S.marques.filter(m => m.k === 'SSTV' && m.f).sort((x, y) => x.a - y.a);
  // Where the time slows down (as the files): a picture coming, a contact of a pass with its sound — heard in real time with the sound.
  const avecSon = new Set(ps.filter(q => q.sons.length).map(q => q.id));
  const autour = m => m.a > m.de ? [m.de - 3000, m.a + 3000] : [m.de - 10000, m.de + 10000];
  S.actifs = S.marques.filter(m => m.k === 'SSTV' || (m.k === 'QSO' && avecSon.has(m.pid))).map(autour);
  S.ecoute = S.marques.filter(m => m.k === 'QSO' && avecSon.has(m.pid)).map(autour);
  // SatMe-PC: the GENESIS voice messages, heard at their time (in real time, as a contact).
  S.voix = []; ps.forEach(q => (q.voix || []).forEach(v => S.voix.push(Object.assign({ pid: q.id }, v))));
  S.voix.sort((a, b) => a.de - b.de);
  S.ecoute = S.ecoute.concat(S.voix.map(v => [v.de - 1000, v.de + v.duree * 1000 + 2000]));
  ps.forEach(bornesPassage); fenetresSession();
  t = o.t != null ? o.t : S.segs[0][0];
  // No margin, one pass whose recording started after its AOS: from where its sound does, not on seconds of silence.
  if (o.t == null && ps.length === 1 && !marges()[0]) { const q = ps[0], d = q.sons.length ? Math.min(...q.sons.map(s => s.o + s.an)) : null; if (d && d > q.de && d < q.a) t = d; }
  S.i = indexA(t);
  dessineListe(); construitVue(z);
  passeA(S.i, true);
  ps.forEach(q => lire('/fiches', { id: q.id }).then(f => { if (S && S.ps.includes(q)) { Object.assign(S.fiches, f); maj(); } }).catch(() => {}));
  chargeSegments();
  chargeChrono();
}
/** The pass shown becomes the [i]th: its sky, its timeline, its sound, its pictures' versions, its panels. */
function passeA(i, force) {
  i = Math.max(0, Math.min(S.ps.length - 1, i));
  if (!force && P === S.ps[i]) return;
  const autre = P !== S.ps[i];
  S.i = i; P = S.ps[i];
  if (autre) { vue0 = P.t0; vue1 = P.t1; activite = []; morceauJoue = ''; carteCadree = false; SS = null; imageVue = ''; }
  segments = P.segments || [];
  majEntete(); dessineCiel(); if (O.vue === 'carte') dessineCarte();
  const id = P.id;
  lire('/activite', { id: id }).then(a => { if (P && P.id === id) { activite = a; dessineFrise(); } }).catch(() => {});
  numPasse(id);
  chargeSstv();
  panneau(); maj();
}
/** The pass whose window holds [tt] (the one before, between two). */
function indexA(tt) { let k = 0; S.segs.forEach((w, i) => { if (tt >= w[0]) k = i; }); return k; }
async function supprimePassage() {
  if (!P || !(await msgDemande(tf('supprimer_q', P.sat + ' · ' + jour(P.de))))) return;
  let j = null; try { j = await envoie('/supprime', { id: P.id }); } catch (e) { return; }
  if (!j || !j.ok) { g('message').textContent = T.hors_ligne; return; }
  arrete();
  const l = await lire('/liste'); passages = l.passages;
  // Several: the others stay together.
  const reste = S.ids.filter(x => x !== P.id);
  if (reste.length) { ouvreEditeur(reste, { zone: S.zone, recharge: true, t: t }); return; }
  S = null; P = null; g('vue').innerHTML = ''; g('vue').appendChild(el('p', { class: 'aide', text: T.choisir }));
  dessineListe();
}
/** The same passes read again (something added to the one shown), where they were. */
function rechargeEditeur() { return ouvreEditeur(S.ids, { zone: S.zone, recharge: true, t: t }); }
// ------------------------------------------------------------ the margins, the paces: the same for one pass or several
/** Before the AOS, after the LOS (ms): « Commencer X min avant l'AOS », « Finir X min après le LOS », 0 to 30 min. */
function marges() { return [Math.max(0, Math.min(30, +O.mAvant || 0)) * 60000, Math.max(0, Math.min(30, +O.mApres || 0)) * 60000]; }
/**
 * What a pass's replay covers: from its margin before the AOS to its margin after the LOS, and what is tied to it
 * a little before or after (a contact logged once the satellite had set, the recording started early).
 */
function bornesPassage(q) {
  const [ma, mp] = marges();
  q.t0 = Math.min(q.de - ma, ...q.sons.map(s => s.o + s.an), ...q.marques.map(m => m.de));
  q.t1 = Math.max(q.a + mp, ...q.marques.map(m => m.a + 5000));
}
/** The margins changed: the windows follow. */
function margesChangees() {
  if (!S) return;
  S.ps.forEach(bornesPassage); fenetresSession();
  vue0 = P.t0; vue1 = P.t1; t = Math.max(S.segs[0][0], Math.min(S.segs[S.segs.length - 1][1], t));
  if (indexA(t) !== S.i) passeA(indexA(t)); else maj();
}
/** The windows: each pass from its margin before the AOS to its margin after the LOS. */
function fenetresSession() {
  const [ma, mp] = marges();
  S.segs = S.ps.map(q => [q.de - ma, q.a + mp]);
  S.duree = S.segs.reduce((s, q) => s + q[1] - q[0], 0);
  S.i = Math.min(S.i, S.segs.length - 1);
  piecesAllure();
}
// The satellites' elements and the station's favourites (the companions), read once.
const TLE = {}; let FAV = null;
async function elementsDe(sat) { if (!(sat in TLE)) TLE[sat] = await Orbites.elements(sat); return TLE[sat]; }
async function favorisStation() { if (!FAV) FAV = await Orbites.favoris(); return FAV; }
function optionsSegments(q) { return { id: q.id, avant: O.avant, apres: O.apres, rapide: O.rapide, surActivite: O.surActivite ? '1' : '0', sstv: O.sstv ? '1' : '0' }; }
/** The accelerated replay's stretches of every pass (normal speed round what was logged or heard, faster elsewhere). */
function chargeSegments() {
  if (!S) return; const s = S;
  S.ps.forEach(q => lire('/segments', optionsSegments(q)).then(l => { if (S !== s) return; q.segments = l; if (q === P) segments = l; piecesAllure(); dessineFrise(); }).catch(() => {}));
}
function construitVue(z) {
  const v = z; v.innerHTML = '';
  v.appendChild(el('div', { class: 'entete', id: 'entete' }));
  const mo = el('div', { class: 'moment' }, [
    el('div', { class: 'heure', id: 'heure' }), el('div', { class: 'val', id: 'angles' }), el('div', { class: 'val', id: 'rx' }),
    el('div', { class: 'smetre', id: 'smetre' }), el('div', { class: 'graduation', id: 'grad' }), el('div', { id: 'lectureS' }),
    el('div', { class: 'aide', id: 'sInfo' }), el('img', { id: 'imageMoment', alt: '' }), el('div', { id: 'carteMoment' }), el('div', { id: 'genesisMoment' })]);
  const ecran = el('div', { class: 'ecran', id: 'ecran' }, [sv('svg', { id: 'ciel', viewBox: '0 0 440 440', preserveAspectRatio: 'xMidYMid meet' }),
    el('canvas', { id: 'carte' }), el('div', { class: 'attrib', id: 'attrib', text: '© OpenStreetMap' }),
    // The globe (SatMe-PC): the passes replayed round the Earth, their contacts and pictures at their time.
    el('canvas', { id: 'globe', title: T.globe_deplacer }),
    el('div', { class: 'bascule' }, [el('button', { id: 'bCiel', text: T.vue_ciel, onclick: () => { quitteDonnees(); montreVue('ciel'); } }),
      el('button', { id: 'bCarte', text: T.vue_carte, onclick: () => { quitteDonnees(); montreVue('carte'); } })].concat(
      window.SATME_PC ? [el('button', { id: 'bGlobe', text: T.vue_globe, onclick: () => { quitteDonnees(); montreVue('globe'); } }),
        // What the satellite sent (GENESIS: telemetry, SSDV picture, voice), over the view.
        el('button', { id: 'bDonnees', class: 'donnees', text: '📡 ' + T.g_onglet, title: T.g_onglet_aide, style: 'display:none',
          onclick: () => { onglet = 'donnees'; panneau(); } })] : [])),
    // « Données du passage »: over the view, its own frames scrolling.
    el('div', { id: 'vueDonnees' }),
    window.SATME_PC ? choixGlobe('globeChoix', 'globeCam') : el('span'),
    el('div', { id: 'encartContacts' }, [
      el('div', { class: 'ec-t' }, [el('span', { class: 'ec-etoile', id: 'ecEtoile' }, [el('i', { text: '✦' }), el('i', { text: '✦' }), el('i', { text: '✧' })]), el('span', { text: T.encart_titre }),
        el('button', { class: 'discret', text: '↺', title: T.encart_remet, onclick: ev => { ev.stopPropagation(); O.encartX = OD.encartX; O.encartY = OD.encartY; garde(); majEncart(); } })]),
      el('div', { class: 'ec-l', id: 'ecListe' })]),
    el('img', { id: 'logoApercu', alt: '', draggable: false }),
    el('div', { id: 'txtCouche' }),
    el('div', { id: 'marqInfo', class: 'stz', style: 'left:8px;top:40px;cursor:default;font-size:12px;padding:2px 8px;border-radius:6px;background:rgba(0,0,0,.6);color:#E8F0F7;pointer-events:none' }),
    el('div', { id: 'stOrig', class: 'stz' }), el('div', { id: 'stTrad', class: 'stz' }), el('div', { id: 'stOrigP', class: 'stz stzp' }), el('div', { id: 'stTradP', class: 'stz stzp' }),
    el('div', { id: 'cadreCasc' }, [el('div', { class: 'cc-t', id: 'ccTitre' }), el('canvas', { id: 'ccToile' }), el('div', { class: 'poignee' })]),
    el('div', { id: 'cadreSstv', title: T.sstv_cadre_aide }, [el('img', { alt: '' }),
      el('div', { class: 'vide' }, [el('b', { text: T.sstv_cadre }), el('span', { text: T.sstv_cadre_aide })]),
      el('button', { class: 'auto discret', text: T.sstv_auto, title: T.sstv_auto_aide }), el('div', { class: 'poignee' })]),
    // The files' cards, here too: the opening one, the next pass's while turning to it, the pictures at the end.
    el('div', { id: 'sCarte' })]);
  // Two columns on a wide screen (the replay on the left, the moment and the lists on the right), one below.
  const gauche = el('div', { class: 'gauche' }), cote = el('div', { class: 'cote' });
  v.appendChild(el('div', { class: 'deux' }, [gauche, cote]));
  gauche.appendChild(ecran); cote.appendChild(mo);
  const s = g('smetre'); for (let i = 0; i < 46; i++) s.appendChild(el('i', { class: (i + 0.5) / 46 > 0.6 ? 'r' : '' }));
  [1, 3, 5, 7, 9].forEach(n => g('grad').appendChild(el('span', { text: String(n), style: 'left:' + (n / 9 * 60) + '%' })));
  [20, 40, 60].forEach(db => g('grad').appendChild(el('span', { class: 'r', text: '+' + db, style: 'left:' + Math.min(97, 60 + db / 60 * 40) + '%' })));
  // The speed of everything: on the PC the video's too (its timeline asked again); above ×1, silent.
  const vit = el('select', { id: 'vitesse', title: window.SATME_PC ? T.vitesse_aide : '', onchange: ev => { vitesse = +ev.target.value; if (!C) g('son').playbackRate = vitesse; chronoAJour(); } },
    [1, 2, 4].map(x => el('option', { value: x, text: '×' + x })));
  vit.value = String(vitesse);
  const acc = el('input', { type: 'checkbox', id: 'accelere' }); acc.checked = O.accelere;
  acc.addEventListener('change', () => { O.accelere = acc.checked; garde(); piecesAllure(); if (joue) synchro(); maj(); if (onglet !== 'moments') panneau(); });
  gauche.appendChild(el('div', { class: 'commandes' }, [
    el('button', { class: 'primaire', id: 'lecture', onclick: bascule }),
    el('button', { class: 'discret', text: '−10 s', onclick: () => cherche(t - 10000) }),
    el('button', { class: 'discret', text: '+10 s', onclick: () => cherche(t + 10000) }),
    el('span', { class: 'aide', text: T.vitesse }), vit,
    el('label', { class: 'aide', title: T.accelere + '. ' + T.accel_aide }, [acc, document.createTextNode(' ' + T.accelere.split(':')[0])]),
    el('span', { class: 'aide', id: 'position' }), el('span', { class: 'aide', id: 'sansSon' })]));
  // Several passes: all of them end to end above the one shown's timeline, the pictures as ticks.
  if (S.ps.length > 1) {
    const fr = el('canvas', { id: 'sFrise', title: T.s_frise }); gauche.appendChild(fr);
    fr.addEventListener('click', ev => { const r = fr.getBoundingClientRect(); chercheSession((ev.clientX - r.left) / r.width); });
  }
  gauche.appendChild(el('canvas', { id: 'frise' }));
  gauche.appendChild(el('div', { class: 'aide', text: T.frise_aide }));
  gauche.appendChild(el('div', { class: 'aide', id: 'friseLegende', text: T.frise_legende }));
  gauche.appendChild(el('div', { class: 'aide', id: 'friseGenesis', text: T.g_frise, style: 'display:none' }));
  gauche.appendChild(el('div', { class: 'rangee', id: 'selection' }));
  gauche.appendChild(el('div', { id: 'sGalerie' }));
  cote.appendChild(el('div', { class: 'onglets' }, [
    el('button', { id: 'oMoments', text: T.moments, onclick: () => { onglet = 'moments'; panneau(); } }),
    el('button', { id: 'oOptions', text: T.onglet_options, onclick: () => { onglet = 'options'; panneau(); } }),
    el('button', { id: 'oFabriquer', text: T.onglet_fabriquer, onclick: () => { onglet = 'fabriquer'; panneau(); } }),
    el('button', { id: 'oAjouter', text: T.n_onglet, onclick: () => { onglet = 'ajouter'; panneau(); } }),
    el('button', { id: 'oDonnees', class: 'donnees', text: '📡 ' + T.g_onglet, title: T.g_onglet_aide, style: 'display:none',
      onclick: () => { onglet = 'donnees'; panneau(); } })]));
  cote.appendChild(el('div', { class: 'panneau', id: 'panneau' }));
  installeFrise(); installeCarte(); installeSstv();
  montreVue(O.vue === 'globe' && !window.SATME_PC ? 'ciel' : O.vue);
}
/** The heading: the pass (or the passes and the one shown), its report, the editor over several, taking it out. */
function majEntete() {
  const e = g('entete'); if (!e) return; e.innerHTML = '';
  const n = S.ps.length, pc = !!window.SATME_PC, ici = jour(P.de) + ' · ' + tf('duree', duree(P.a - P.de), P.el);
  if (n > 1) e.appendChild(el('span', { class: 's', text: S.sat + ' · ' + tf('s_resume', n, S.images.length) }));
  else e.appendChild(el('span', { class: 's', text: P.sat }));
  e.appendChild(el('span', { class: 'd', text: (n > 1 ? jour(S.ps[0].de) + ' → ' + jour(S.ps[n - 1].a) + ' — ' + tf('s_passage', S.i + 1, n) + ' : ' : '') +
    ici + (P.loc ? ' · ' + P.loc : '') + (P.tp ? ' · ' + P.tp : '') }));
  // The observation report (SatMe-PC): its own page, beside the replay — of the pass shown.
  if (pc) e.appendChild(el('a', { class: 'discret', id: 'lienRapport', target: '_blank', href: url('/rapport', { id: P.id }), text: T.rapport }));
  // The same editor over several passes: this satellite's, the day before to the day after.
  if (pc && n === 1) e.appendChild(el('button', { class: 'discret', text: '🌍 ' + T.s_autour, title: T.session_aide,
    onclick: () => construitSession({ sat: P.sat, de: P.de - 86400000, a: P.de + 86400000, images: false, lance: true }) }));
  if (n > 1) e.appendChild(el('button', { class: 'discret', text: T.s_ouvrir, onclick: () => ouvre(P.id) }));
  // Taken out of the journal, asked first: its recordings, pictures and contacts stay.
  e.appendChild(el('button', { class: 'discret', style: 'color:var(--rose)', text: T.supprimer, onclick: supprimePassage }));
  const ss = g('sansSon'); if (ss) ss.textContent = P.sons.length ? '' : T.sans_son;
}
// ------------------------------------------------------------ the SSTV picture over the replay
// Where the video puts it: placed by hand (shares of the view: left, top, width;
// 4:3, 15 to 90 % of the width, inside the view; kept by the station), else by
// itself, at the top, in the corner away from the satellite. The view: the
// file's frame on the Make tab (PC), else the replay (the phone's: its square).
let cadreSstv = null, tailleSstv = 0, satEcranX = null;
function lisCadre(s) { const v = String(s || '').split(',').map(x => x.trim() === '' ? NaN : +x); return v.length === 3 && v.every(isFinite) ? { x: v[0], y: v[1], l: v[2] } : null; }
function texteCadre(c) { return c ? [c.x, c.y, c.l].map(v => v.toFixed(4)).join(',') : 'auto'; }
function vueSstv() {
  const e = g('ecran'); if (!e) return null; const W = e.clientWidth, H = e.clientHeight; if (!W || !H) return null;
  const f = onglet === 'fabriquer' ? cadreFichier() : null;
  if (f) return { x: f.fx, y: f.fy, w: f.fw, h: f.vh, dp: Math.min(f.fw / 360, f.fh / 480) };
  if (window.SATME_PC) return { x: 0, y: 0, w: W, h: H, dp: Math.min(W / 360, H / 380) };
  const c = Math.min(W, H); return { x: (W - c) / 2, y: (H - c) / 2, w: c, h: c, dp: c / 360 };
}
function placeSstv(c, w, h) {
  const l = Math.min(Math.max(0.15, Math.min(0.9, c.l)) * w, h * 4 / 3), lh = l * 3 / 4;
  return { x: Math.max(0, Math.min(w - l, c.x * w)), y: Math.max(0, Math.min(h - lh, c.y * h)), l: l, h: lh };
}
function satX(v) {
  let x = null;
  if (O.vue === 'carte') x = satEcranX;
  else if (O.vue === 'globe') x = Orbites.satEcranX();
  else { const s = g('sat'), e = g('ecran'); if (s && e) { const a = s.getBoundingClientRect(); if (a.width) x = a.left + a.width / 2 - e.getBoundingClientRect().left; } }
  return x == null ? 0.5 : (x - v.x) / v.w;
}
function placeAuto(v) {
  const l = tailleSstv > 0 ? v.w * tailleSstv : Math.min(v.w * 0.42, v.h * 0.5 * 4 / 3), m = 8 * v.dp;
  return { x: satX(v) >= 0.5 ? m : v.w - l - m, y: m, l: l, h: l * 3 / 4 };
}
function borneSstv(c, v) { const r = placeSstv(c, v.w, v.h); return { x: r.x / v.w, y: r.y / v.h, l: r.l / v.w }; }
function majSstv() {
  majFt();
  const o = g('cadreSstv'); if (!o || !P) return;
  const v = vueSstv(), possible = !!(O.sstv && v && P.marques.some(m => m.k === 'SSTV' && m.f));
  o.classList.toggle('possible', possible);
  if (!possible) return;
  const r = cadreSstv ? placeSstv(cadreSstv, v.w, v.h) : placeAuto(v);
  Object.assign(o.style, { left: (v.x + r.x) + 'px', top: (v.y + r.y) + 'px', width: r.l + 'px', height: r.h + 'px' });
  o.classList.toggle('manuel', !!cadreSstv);
  const img = P.marques.find(m => m.k === 'SSTV' && m.f && t >= m.de && t <= m.a + 4000), im = o.firstChild;
  if (img) { if (im.dataset.f !== img.f + '#' + tourVersion) { im.src = url('/image', { f: img.f, id: P.id, n: tourVersion }); im.dataset.f = img.f + '#' + tourVersion; }
    im.style.clipPath = 'inset(0 0 ' + ((1 - Math.max(0, Math.min(1, (t - img.de) / Math.max(1, img.a - img.de)))) * 100).toFixed(1) + '% 0)'; }
  o.classList.toggle('vu', !!img);
}
function installeSstv() {
  const o = g('cadreSstv'); let pres = null, envoi = 0;
  const retiens = () => { clearTimeout(envoi); envoi = setTimeout(() => lire('/cadreSstv', { v: cadreSstv ? texteCadre(cadreSstv) : '' }).catch(() => {}), 300); };
  const ici = v => cadreSstv ? placeSstv(cadreSstv, v.w, v.h) : placeAuto(v);
  o.addEventListener('pointerdown', ev => {
    if (ev.target.classList.contains('auto')) return;
    ev.preventDefault(); ev.stopPropagation(); const v = vueSstv(); if (!v) return;
    o.setPointerCapture(ev.pointerId); o.classList.add('prise');
    pres = { x: ev.clientX, y: ev.clientY, r: ici(v), v: v, taille: ev.target.classList.contains('poignee') };
  });
  o.addEventListener('pointermove', ev => {
    if (!pres) return; const dx = ev.clientX - pres.x, dy = ev.clientY - pres.y, r = pres.r, v = pres.v;
    // The corner: the larger of the two pulls, the picture staying 4:3 from its top left.
    const c = pres.taille ? { x: r.x / v.w, y: r.y / v.h, l: Math.max(r.l + dx, (r.h + dy) * 4 / 3) / v.w }
      : { x: (r.x + dx) / v.w, y: (r.y + dy) / v.h, l: r.l / v.w };
    cadreSstv = borneSstv(c, v); majSstv();
  });
  const lache = () => { if (!pres) return; pres = null; o.classList.remove('prise'); retiens(); };
  o.addEventListener('pointerup', lache); o.addEventListener('pointercancel', lache);
  o.addEventListener('wheel', ev => {
    ev.preventDefault(); const v = vueSstv(); if (!v) return;
    const r = ici(v), l = r.l * (ev.deltaY > 0 ? 1 / 1.1 : 1.1);
    cadreSstv = borneSstv({ x: (r.x + (r.l - l) / 2) / v.w, y: (r.y + (r.h - l * 3 / 4) / 2) / v.h, l: l / v.w }, v); majSstv(); retiens();
  }, { passive: false });
  o.querySelector('.auto').addEventListener('click', ev => { ev.stopPropagation(); cadreSstv = null; majSstv(); retiens(); });
}
// ------------------------------------------------------------ the file's frame (PC)
// Making a file on the PC: where its view and its caption fall on the replay (16:9, or a phone's 9:16 upright,
// the caption under the view as high as the station draws it), the largest such frame the screen holds. The
// sky and the globe are drawn in its view, as the file shows them; the map's centre and scale are sent from it.
function cadreFichier() {
  const e = g('ecran'); if (!window.SATME_PC || !e) return null;
  const W = e.clientWidth, H = e.clientHeight; if (!W || !H) return null;
  const tel = O.format === 'telephone', A = tel ? 9 / 16 : 16 / 9;
  const fw = Math.min(W, H * A), fh = fw / A;
  // The caption's share of the frame at the texts' size: in 16:9 three rows (27 + 65 × size units of 1/480 of the
  // height, at most 28 %, as RenduPc and LegendePc.hauteurLarge draw it); upright about as high as its rows ask.
  const k = Math.max(.6, Math.min(2.5, +O.police || 1));
  const part = tel ? Math.min(.45, .045 + .2 * k) : Math.min(.28, (27 + 65 * k) / 480);
  return { fx: (W - fw) / 2, fy: (H - fh) / 2, fw: fw, fh: fh, vh: fh * (1 - part), W: W, H: H, vertical: tel };
}
function dessineCadre() {
  let o = g('cadreF'); const c = P && onglet === 'fabriquer' ? cadreFichier() : null;
  const vues = [g('ciel'), g('globe')].filter(x => x);
  if (!c) { if (o) o.remove(); vues.forEach(x => ['left', 'top', 'width', 'height'].forEach(k => x.style[k] = '')); return; }
  if (!o) { o = el('div', { id: 'cadreF' }, [el('div', { class: 'vueF' }), el('div', { class: 'legF' }), el('div', { class: 'fmtF' })]); g('ecran').appendChild(o); }
  const [v, l, f] = o.children;
  Object.assign(v.style, { left: c.fx + 'px', top: c.fy + 'px', width: c.fw + 'px', height: c.vh + 'px' });
  Object.assign(l.style, { left: c.fx + 'px', top: (c.fy + c.vh) + 'px', width: c.fw + 'px', height: (c.fh - c.vh) + 'px' });
  l.innerHTML = ''; l.classList.toggle('col', !c.vertical);
  // 16:9: the satellite and the time on the left, the station and the session's pass on the right, as in the file.
  if (c.vertical) { l.appendChild(el('b', { text: P.sat })); l.appendChild(el('span', { text: jour(t) + (P.loc ? ' · ' + P.loc : '') +
    (S.ps.length > 1 ? ' · ' + tf('s_passage', S.i + 1, S.ps.length) : '') })); }
  else { l.appendChild(el('div', {}, [el('b', { text: P.sat }), el('span', { text: jour(t) })]));
    l.appendChild(el('div', { class: 'dr' }, [el('span', { text: (S.ps.length > 1 ? tf('s_passage', S.i + 1, S.ps.length) + ' · ' : '') + 'SatMe' }),
      el('span', { text: [P.indicatif, P.loc].filter(v => v).join(' · ') })])); }
  f.textContent = c.vertical ? T.format_portrait : T.format_paysage;
  // The sky and the globe as the file draws them: in its view.
  vues.forEach(x => Object.assign(x.style, { left: c.fx + 'px', top: c.fy + 'px', width: c.fw + 'px', height: c.vh + 'px' }));
}

/* The globe's choices (look, camera, cities, their names, details). */
function choixGlobe(id, idCam) {
  const sel = (attrs, l, v) => { const s = el('select', attrs, l.map(c => el('option', { value: c[0], text: c[1] }))); s.value = v; return s; };
  return el('div', { class: 'globe-choix', id: id }, [
    sel({ class: 'ob-style-choix', onchange: ev => Orbites.style(ev.target.value) }, Orbites.styles(), Orbites.styleActif()),
    sel({ id: idCam, onchange: ev => { Orbites.camera(ev.target.value); chronoAJour(); } }, [['espace', T.cam_ensemble], ['poursuite', T.cam_poursuite], ['sol', T.cam_station], ['satellite', T.cam_satellite]], Orbites.cameraActive()),
    sel({ title: T.villes, onchange: ev => Orbites.villes(ev.target.value) }, [['toutes', T.villes + ' : ' + T.v_toutes], ['capitales', T.villes + ' : ' + T.v_capitales], ['aucune', T.villes + ' : ' + T.v_aucune]], Orbites.villesActives()),
    sel({ onchange: ev => Orbites.etiquettes(ev.target.value) }, [['nom', T.e_nom], ['drapeau', T.e_drapeau], ['nomdrapeau', T.e_nomdrapeau]], Orbites.etiquettesActives()),
    sel({ title: T.detail, onchange: ev => Orbites.detail(+ev.target.value) }, [['0', T.detail + ' : ' + T.d_0], ['1', T.detail + ' : ' + T.d_1], ['2', T.detail + ' : ' + T.d_2]], String(Orbites.detailActif()))]);
}
/** The view: the sky or the map of the pass shown (one after the other), or the globe round all of them (SatMe-PC). */
function montreVue(v) {
  if (v === 'globe' && !window.SATME_PC) v = 'ciel';
  O.vue = v; garde();
  g('ciel').style.display = v === 'ciel' ? 'block' : 'none';
  g('carte').style.display = v === 'carte' ? 'block' : 'none';
  g('attrib').style.display = v === 'carte' ? 'block' : 'none';
  g('globe').style.display = v === 'globe' ? 'block' : 'none';
  if (g('globeChoix')) g('globeChoix').style.display = v === 'globe' ? 'flex' : 'none';
  g('bCiel').classList.toggle('actif', v === 'ciel'); g('bCarte').classList.toggle('actif', v === 'carte');
  if (g('bGlobe')) g('bGlobe').classList.toggle('actif', v === 'globe');
  if (v === 'carte') dessineCarte();
  if (v === 'globe') {
    g('globeChoix').firstChild.value = Orbites.styleActif();
    g('globeCam').value = ['poursuite', 'sol', 'satellite'].includes(Orbites.cameraActive()) ? Orbites.cameraActive() : 'espace';
    if (g('globeCam').value === 'espace') Orbites.camera('espace');
    lanceGlobe();
  }
  dessineCadre(); majSstv();
}
/**
 * The globe round all the passes: their tracks, contacts and pictures; the satellite seen coming before each AOS, going
 * after each LOS (its elements); as large as the zooms say (as the files show it), the wheel changing the one of the moment.
 */
function lanceGlobe() {
  const sol = []; S.ps.forEach(q => (q.sol || []).forEach(x => sol.push(x))); sol.sort((x, y) => x[0] - y[0]);
  const q0 = S.ps[0];
  Orbites.rejeu(g('globe'), { id: 'editeur:' + S.version + ':' + S.ids.join(','), sat: S.sat, sol: sol, qth: q0.qth, indicatif: q0.indicatif, locator: q0.loc,
    marques: S.marques, tle: q0.tle, image: m => url('/image', { f: m.f, id: m.pid, n: tourVersion }), horloge: () => t, cartes: () => !!O.vignettes,
    // The page's heights are the files' sizes the other way round (3.5 / size).
    hauteur: () => S ? 3.5 / zoomSession() : 3.5, molette: moletteSession, nomStation: () => !!O.locator,
    // The FT4/FT8 stations where their locators say (the same list for the map), named as asked.
    stationsFt: () => O.ftCarte && P && P.ftc ? P.ftc : FTC_VIDE, ftMode: () => O.ftCarteMode,
    liensFt: () => O.ftLiens && P && P.lia ? P.lia.l : FTC_VIDE }).then(() => compagnons());
}

// ------------------------------------------------------------ the side panels
function caseOpt(cle, lib, apres) {
  const c = el('input', { type: 'checkbox' }); c.checked = !!O[cle];
  c.addEventListener('change', () => { O[cle] = c.checked; garde(); if (apres) apres(); maj(); });
  return el('label', { class: 'rangee' }, [c, el('span', { text: lib })]);
}
function nombreOpt(cle, lib, min, max, apres) {
  const i = el('input', { type: 'number', min: min, max: max, value: O[cle] });
  i.addEventListener('change', () => { O[cle] = Math.max(min, Math.min(max, +i.value || 0)); i.value = O[cle]; garde(); if (apres) apres(); });
  return el('label', { class: 'rangee' }, [el('span', { text: lib }), i]);
}
function panneau() {
  if (onglet === 'rejeu') onglet = 'options';
  if (onglet === 'donnees' && !aDonnees()) onglet = 'moments';
  ['Moments', 'Options', 'Fabriquer', 'Ajouter', 'Donnees'].forEach(o => g('o' + o).classList.toggle('actif', onglet === o.toLowerCase()));
  majOngletDonnees();
  const p = g('panneau'); p.innerHTML = '';
  if (onglet === 'moments') panneauMoments(p); else if (onglet === 'options') panneauOptions(p);
  else if (onglet === 'ajouter') panneauAjouter(p); else if (onglet === 'donnees') panneauDonnees(p); else panneauExports(p);
  montreDonnees(onglet === 'donnees');
  dessineCadre(); majSstv(); majElements();
}
function panneauMoments(p) {
  // Several passes: each to go to (or to open alone), then the moments of the one shown.
  if (S.ps.length > 1) {
    p.appendChild(titreBloc(T.s_passages));
    S.ps.forEach((q, i) => {
      const haut = Math.round((q.pts || []).reduce((m, x) => x[2] > m ? x[2] : m, 0)), n = S.images.filter(m => m.pid === q.id).length;
      p.appendChild(el('div', { class: 'mo pa' + (i === S.i ? ' actif' : ''), 'data-i': i, onclick: () => allerPassage(i) }, [
        el('span', { class: 'h', text: String(i + 1) }), el('span', { class: 't', text: jour(q.de) }),
        el('span', { class: 'x', text: haut + '° · ' + duree(q.a - q.de) + (n ? ' · ' + n + ' SSTV' : '') + (q.sons.length ? ' · ♪' : '') }),
        el('button', { class: 'discret', text: T.s_ouvrir, onclick: ev => { ev.stopPropagation(); ouvre(q.id); } })]));
    });
    p.appendChild(titreBloc(T.moments + ' · ' + tf('s_passage', S.i + 1, S.ps.length)));
  }
  if (!P.marques.length) p.appendChild(el('p', { class: 'aide', text: T.aucun_moment }));
  P.marques.slice().sort((a, b) => a.de - b.de).forEach(m => {
    const k = couleur(m), f = fiches[m.t] || fiches[(m.t || '').split('-')[0]];
    const kids = [el('span', { class: 'pastille', style: 'background:' + COUL[k] }), el('span', { class: 'h', text: hms(m.de) }),
      el('span', { class: 't', text: m.t || T.signet }),
      el('span', { class: 'x', text: [m.d || (m.k === 'SSTV' ? T.sstv : ''), f ? [f.nom, f.qth, f.loc].filter(x => x).join(' · ') : ''].filter(x => x).join(' — ') })];
    if (m.f) kids.splice(1, 0, el('img', { src: url('/vignette', { f: m.f, w: 160, id: P.id, n: tourVersion }), loading: 'lazy' }));
    kids.push(el('button', { class: 'discret', text: T.choisir_morceau, onclick: ev => {
      ev.stopPropagation(); sel = [m.de - (m.k === 'SSTV' ? 1000 : O.avant * 1000), m.a + (m.k === 'QSO' ? O.apres * 1000 : 3000)];
      S.titre = m.k === 'SSTV' ? 'SSTV ' + hms(m.de) : (m.k === 'SIGNET' ? (m.t || T.signet) : (m.k === 'QSO' ? 'QSO ' : 'APRS ') + m.t);
      deQuoi = 'sel'; zoomSur(sel); maj(); } }));
    p.appendChild(el('div', { class: 'mo', onclick: () => { cherche(m.de - (m.k === 'SSTV' ? 1000 : O.avant * 1000)); if (!joue) bascule(); } }, kids));
  });
  if (P.sons.length) {
    p.appendChild(el('div', { class: 'aide', text: T.sons, style: 'margin-top:8px' }));
    P.sons.forEach(s => p.appendChild(el('div', { class: 'rangee' }, [
      el('a', { href: url('/son', { id: P.id, n: s.n }), download: s.nom, text: '⤓ ' + s.nom }),
      el('span', { class: 'aide', text: hms(s.o + s.an) + ' · ' + duree(s.du - s.an) }),
      window.SATME_PC ? el('button', { class: 'discret', text: '〰 ' + T.ae_ouvrir, onclick: () => aeOuvre(s) }) : el('span')])));
  }
  // SatMe-PC: what a GENESIS satellite sent (telemetry, SSDV picture, voice): all of it in « Données du passage ».
  if (aDonnees()) p.appendChild(el('button', { class: 'primaire', style: 'margin-top:8px;width:100%', text: '📡 ' + T.g_voir + ' — ' + texteCompteurs(),
    onclick: () => { onglet = 'donnees'; panneau(); } }));
  else if (P.relire) panneauGenesis(p);
  // The pass's Doppler/CAT log, when it was kept.
  if (P.doppler && P.doppler.length) {
    p.appendChild(el('div', { class: 'aide', text: T.doppler, style: 'margin-top:8px' }));
    P.doppler.forEach(n => p.appendChild(el('div', { class: 'rangee' }, [
      el('a', { href: url('/doppler', { nom: n }), download: n, text: '⤓ ' + n })])));
  }
}
// ------------------------------------------------------------ the GENESIS voice messages of the pass (SatMe-PC)
// Each: its time, length, packets (the missing ones are silence in the sound), a player, and what « Phonie → texte »
// wrote of it — asked by a gesture, the over then followed until it comes (3 min at most).
let voixAttente = {}, voixSuivi = 0, voixErreur = {}, voixAFaire = false;
function secondes(x) { return (Math.round(x * 10) / 10).toLocaleString(document.documentElement.lang || undefined) + ' s'; }
function dessineVoix() {
  const b = g('voixBloc'); if (!b || !P) return;
  // Not redrawn under a sound playing (its player would stop): later, by the follow-up.
  if ([...b.querySelectorAll('audio')].some(a => !a.paused)) { voixAFaire = true; return; }
  voixAFaire = false; b.innerHTML = '';
  P.voix.forEach(v => {
    const total = v.recus + v.manquants.length;
    const kids = [el('div', { class: 'rangee' }, [el('span', { class: 'h', text: hms(v.de) }),
      el('span', { class: 'aide', text: [secondes(v.duree), tf('voix_paquets', v.recus, total),
        v.manquants.length ? tf('voix_manquants', v.manquants.join(', ')) : ''].filter(x => x).join(' · ') }),
      el('a', { class: 'discret', href: url('/voix', { nom: v.nom, format: 'c2' }), download: v.nom + '.c2', text: '⤓ .c2', title: T.voix_c2 })]),
      el('audio', { controls: '', preload: 'none', src: url('/voix', { nom: v.nom }), style: 'width:100%;height:30px' })];
    if (v.texte) {
      kids.push(el('div', { style: 'font-style:italic;margin:2px 0', text: '« ' + v.texte + ' »' + (v.langue ? ' (' + v.langue + ')' : '') }));
      if (v.traduction) kids.push(el('div', { class: 'aide', text: v.traduction }));
      else if (P.voixTrad) {
        // « Translate to English » only where the PC offers it (the phone's page has no such route: nothing shown).
        const r = el('div', { class: 'rangee' });
        if (tradAttente[v.nom]) r.appendChild(el('span', { class: 'aide', text: T.voix_trad_en_cours }));
        else r.appendChild(el('button', { class: 'discret', text: T.voix_trad, title: T.voix_trad_aide, onclick: () => traduisVoix(v.nom) }));
        const m = tradErreur[v.nom] || v.tradErr;
        if (m) r.appendChild(el('span', { class: 'aide', style: 'color:var(--rose)', text: T['voix_trad_' + m] || m }));
        kids.push(r);
      }
    } else if (P.voixTexte) {
      const r = el('div', { class: 'rangee' });
      if (voixAttente[v.nom]) r.appendChild(el('span', { class: 'aide', text: T.voix_en_cours }));
      else r.appendChild(el('button', { class: 'discret', text: T.voix_transcrire, title: T.voix_transcrire_aide, onclick: () => transcritVoix(v.nom) }));
      if (voixErreur[v.nom]) r.appendChild(el('span', { class: 'aide', style: 'color:var(--rose)', text: voixErreur[v.nom] }));
      kids.push(r);
    }
    b.appendChild(el('div', { style: 'margin:4px 0 8px' }, kids));
  });
  if (P.voixTrad && P.voix.some(v => v.texte && !v.traduction && !tradAttente[v.nom]))
    b.appendChild(el('button', { class: 'discret', text: T.voix_trad_tout, title: T.voix_trad_aide, onclick: () => traduisVoix('') }));
}
let tradAttente = {}, tradErreur = {};
async function traduisVoix(nom) {
  const cibles = nom ? [nom] : (P.voix || []).filter(v => v.texte && !v.traduction).map(v => v.nom);
  cibles.forEach(n => { delete tradErreur[n]; });
  let j; try { j = await envoie('/journal/traduis', { id: P.id, nom: nom }); } catch (x) { return; }
  if (j.ok) { const t = Date.now(); cibles.forEach(n => { tradAttente[n] = t; }); }
  else cibles.forEach(n => { tradErreur[n] = j.raison === 'vide' ? 'echec' : (j.raison || 'echec'); });
  dessineVoix();
  if (j.ok && !voixSuivi) voixSuivi = setTimeout(suisVoix, 3000);
}
async function transcritVoix(nom) {
  delete voixErreur[nom];
  let j; try { j = await envoie('/voix/transcrit', { nom: nom }); } catch (x) { return; }
  if (j.ok) voixAttente[nom] = Date.now(); else voixErreur[nom] = j.erreur || T.echec;
  dessineVoix();
  if (j.ok && !voixSuivi) voixSuivi = setTimeout(suisVoix, 3000);
}
async function suisVoix() {
  voixSuivi = 0;
  const ids = Object.keys(voixAttente), tids = Object.keys(tradAttente); if ((!ids.length && !tids.length && !voixAFaire) || !P) return;
  try {
    const l = await lire('/voix/liste', { id: P.id });
    if (Array.isArray(l) && l.length) P.voix = l;
  } catch (x) {}
  const now = Date.now();
  ids.forEach(n => {
    const v = (P.voix || []).find(x => x.nom === n);
    if (!v || v.texte) delete voixAttente[n];
    else if (now - voixAttente[n] > 180000) { delete voixAttente[n]; voixErreur[n] = T.voix_rien; }
  });
  tids.forEach(n => {
    const v = (P.voix || []).find(x => x.nom === n);
    if (!v || v.traduction || v.tradErr) delete tradAttente[n];
    else if (now - tradAttente[n] > 180000) { delete tradAttente[n]; tradErreur[n] = 'echec'; }
  });
  dessineVoix();
  if (Object.keys(voixAttente).length || Object.keys(tradAttente).length || voixAFaire) voixSuivi = setTimeout(suisVoix, 3000);
}
// ------------------------------------------------------------ what a GENESIS satellite sent (SatMe-PC)
// The telemetry frames made readable (each at the time it was heard: a click goes there, ▸ shows its values), the
// SSDV picture as it stands put together over every pass (missing blocks hatched), the pass's recordings read again.
let genesisOuvert = {}, relectureSuivi = 0, relectureTexte = '', voixJouee = '';
function nombreG(v, u) {
  if (v == null) return '—';
  const s = (Math.round(v * 10) / 10).toLocaleString(document.documentElement.lang || undefined);
  return u ? s + ' ' + u : s;
}
function valeurG(c) { return c.x != null ? c.x : nombreG(c.v, c.u); }
function horlogeG(sec) { const j = Math.floor(sec / 86400), r = sec % 86400; return tf('g_jours', j) + ' ' + p2(Math.floor(r / 3600)) + ':' + p2(Math.floor(r / 60) % 60) + ':' + p2(r % 60); }
function courbeG(s) {
  const vs = s.v.map(x => x == null ? null : +x), ok = vs.filter(x => x != null);
  if (ok.length < 2) return el('span');
  const mn = Math.min.apply(null, ok), mx = Math.max.apply(null, ok), W = 240, H = 44, d = [];
  vs.forEach((x, i) => { if (x == null) return; const px = i / (vs.length - 1) * W, py = H - 4 - (mx > mn ? (x - mn) / (mx - mn) : .5) * (H - 8);
    d.push((d.length ? 'L' : 'M') + px.toFixed(1) + ' ' + py.toFixed(1)); });
  const c = sv('svg', { viewBox: '0 0 ' + W + ' ' + H, width: '100%', height: H, preserveAspectRatio: 'none' });
  c.appendChild(sv('path', { d: d.join(' '), fill: 'none', stroke: '#7FD0FF', 'stroke-width': 1.6 }));
  return el('div', {}, [c, el('div', { class: 'aide', text: tf('g_serie', nombreG(mn, s.u), nombreG(mx, s.u)) })]);
}
function tableG(f) {
  const kids = [];
  if (f.horloge != null) kids.push(el('div', { class: 'aide', text: tf('g_horloge', horlogeG(f.horloge)) }));
  if (f.serie) kids.push(courbeG(f.serie));
  if (f.bbs) {
    const pleins = f.bbs.filter(b => b.de);
    if (!pleins.length) kids.push(el('div', { class: 'aide', text: T.g_bbs_vide }));
    else kids.push(el('table', { class: 'tlmG' }, pleins.map(b => el('tr', {}, [el('td', { text: b.de }), el('td', { text: b.m }), el('td', { class: 'v', text: b.voix ? '♪ ' + b.voix : '' })]))));
  }
  if (!f.bbs && f.champs.length) kids.push(el('table', { class: 'tlmG' }, f.champs.map(c => el('tr', {}, [el('td', { text: c.l }), el('td', { class: 'v', text: valeurG(c) })]))));
  return el('div', {}, kids);
}
/** A picture's strip: each pass its colour, the missing packets dark. */
function bandeG(s) {
  const tot = (s.bande || []).reduce((n, r) => n + r[1], 0) || 1, cl = ['#3FE0C8', '#FFC21A', '#B98CFF', '#FF8A1F', '#4C8DFF', '#FF4FA3'];
  return el('div', { class: 'bandeG' }, (s.bande || []).map(r => el('i', { style: 'width:' + (r[1] / tot * 100) + '%;background:' + (r[2] < 0 ? 'transparent' : cl[r[2] % cl.length]) })));
}
function texteSsdv(s) {
  return [s.complete ? T.g_complete : tf('g_paquets', s.recus, s.total, s.pourcent) + (s.estime ? ' ' + T.g_estime : ''),
    (s.passages || []).length > 1 ? tf('g_passages', s.passages.length) : ''].filter(x => x).join(' · ');
}
function panneauGenesis(p, sansImages) {
  const G = P.genesis || { tlm: [], ssdv: [] };
  p.appendChild(el('div', { class: 'aide', text: T.g_titre + (G.tlm.length ? ' · ' + tf('g_trames', G.tlm.length) : ''), title: T.g_aide, style: 'margin-top:8px' }));
  if (!sansImages) G.ssdv.forEach(s => {
    p.appendChild(el('div', { class: 'aide', text: T.g_ssdv + ' · ' + (s.titre || s.cle), title: T.g_ssdv_aide }));
    p.appendChild(el('img', { src: url('/ssdv', { img: s.cle, v: s.recus }), alt: '', style: 'width:100%;max-width:360px;border-radius:5px;display:block', loading: 'lazy' }));
    p.appendChild(bandeG(s));
    p.appendChild(el('div', { class: 'aide', text: texteSsdv(s) }));
    p.appendChild(el('div', { class: 'aide', text: tf('g_ici', (s.ici || []).length, s.nouveaux || 0) }));
  });
  G.tlm.forEach((f, i) => {
    const cleF = P.id + '#' + i, ouvert = !!genesisOuvert[cleF];
    const det = el('div', { style: ouvert ? '' : 'display:none' }, ouvert ? [tableG(f)] : []);
    const fl = el('button', { class: 'discret', text: ouvert ? '▾' : '▸', onclick: ev => { ev.stopPropagation();
      genesisOuvert[cleF] = !genesisOuvert[cleF]; det.innerHTML = ''; if (genesisOuvert[cleF]) det.appendChild(tableG(f));
      det.style.display = genesisOuvert[cleF] ? '' : 'none'; fl.textContent = genesisOuvert[cleF] ? '▾' : '▸'; } });
    p.appendChild(el('div', { class: 'mo', onclick: () => cherche(f.t - 1000) }, [
      el('span', { class: 'pastille', style: 'background:#7FD0FF' }), el('span', { class: 'h', text: hms(f.t) }),
      el('span', { class: 't', text: f.nom }), el('span', { class: 'x', text: f.resume || '' }), fl]));
    p.appendChild(det);
  });
  if (P.relire) {
    p.appendChild(el('div', { class: 'rangee' }, [el('button', { class: 'discret', text: T.g_relire, title: T.g_relire_aide, onclick: relireGenesis }),
      el('span', { class: 'aide', id: 'relectureG', text: relectureTexte })]));
  }
}
async function relireGenesis() {
  let j; try { j = await envoie('/genesis/relire', { id: P.id }); } catch (x) { return; }
  relectureTexte = j.ok ? tf('g_relecture', 0, '…') : (j.erreur || T.echec);
  if (g('relectureG')) g('relectureG').textContent = relectureTexte;
  if (j.ok && !relectureSuivi) relectureSuivi = setTimeout(suisRelecture, 3000);
}
async function suisRelecture() {
  relectureSuivi = 0;
  let r; try { r = await lire('/genesis/relecture'); } catch (x) { return; }
  relectureTexte = r.enCours ? tf('g_relecture', r.faits || 0, r.fichiers || 0) : tf('g_relu', r.trames || 0, r.voix || 0, r.nouveaux || 0);
  if (g('relectureG')) g('relectureG').textContent = relectureTexte;
  if (r.enCours) { relectureSuivi = setTimeout(suisRelecture, 3000); return; }
  // Done: what the pass holds now.
  if (P) try { const q = await lire('/passage', { id: P.id }); P.genesis = q.genesis; P.voix = q.voix; S.voix = S.voix.filter(v => v.pid !== P.id)
    .concat((q.voix || []).map(v => Object.assign({ pid: P.id }, v))).sort((a, b) => a.de - b.de); if (onglet === 'moments' || onglet === 'donnees') panneau(); } catch (x) {}
}
/** The voice message being said at [tt] (from its first packet heard, as long as it lasts). */
function voixA(tt) { return (S && S.voix || []).find(v => tt >= v.de && tt < v.de + v.duree * 1000 + 300); }
/** Under the replay: the voice message of the moment, heard with the pass (its recording turned down meanwhile). */
function synchroVoix() {
  let a = g('voixSon');
  if (!a) { a = el('audio', { id: 'voixSon', preload: 'auto' }); a.style.display = 'none'; document.body.appendChild(a); }
  const v = joue && O.avecSon && S && !S.trans ? voixA(t) : null, son = g('son');
  if (son) son.volume = v ? 0.25 : 1;
  if (!v) { if (!a.paused) a.pause(); voixJouee = ''; return; }
  const pos = (t - v.de) / 1000;
  if (C) chAudio(a, allureVue); else a.playbackRate = vitesse;
  if (voixJouee !== v.nom) { voixJouee = v.nom; a.src = url('/voix', { nom: v.nom });
    a.addEventListener('loadedmetadata', () => { a.currentTime = Math.max(0, (t - v.de) / 1000); if (C) chAudio(a, allureVue); a.play().catch(() => {}); }, { once: true }); return; }
  if (Math.abs(a.currentTime - pos) > (C ? 0.8 * Math.max(1, allureVue) : 0.8) && pos < a.duration) a.currentTime = pos;
  if (a.paused && pos < (a.duration || 1e9)) a.play().catch(() => {});
}
/** The moment's box: the voice being said, the last telemetry heard, the SSDV picture once its first packet of the pass came. */
let ssdvVu = '';
function majGenesis() {
  const b = g('genesisMoment'); if (!b || !P) return;
  const G = P.genesis || { tlm: [], ssdv: [] };
  const v = voixA(t), f = G.tlm.filter(x => x.t <= t && t - x.t < 120000).pop(), s = G.ssdv.find(x => t >= x.de);
  const cle = [v ? v.nom : '', f ? f.t : '', s ? s.cle + '#' + s.recus : ''].join('|');
  if (b.dataset.cle === cle) {
    // The same moment: the picture grown by the packets come since.
    const im = s && b.querySelector('img'); if (im) { chargeImg(im, ssdvSrc(s, t)); const x = g('genesisMomentTx'); if (x) x.textContent = T.g_ssdv + ' · ' + texteInstant(s, t); }
    return;
  }
  b.dataset.cle = cle; b.innerHTML = '';
  if (v) b.appendChild(el('div', { class: 'gv', text: '♪ ' + T.g_voix + (v.texte ? ' — « ' + v.texte + ' »' : '') }));
  if (f) { b.appendChild(el('div', {}, [el('span', { class: 'pastille', style: 'background:#7FD0FF' }), el('b', { text: f.nom })]));
    if (f.resume) b.appendChild(el('div', { class: 'nom', text: f.resume })); }
  if (s) { const im = el('img', { alt: '', title: T.g_loupe_aide, style: 'cursor:zoom-in', onclick: () => loupe(s) }); b.appendChild(im); chargeImg(im, ssdvSrc(s, t));
    b.appendChild(el('div', { class: 'nom', id: 'genesisMomentTx', text: T.g_ssdv + ' · ' + texteInstant(s, t) })); }
}
/** On the timeline: each telemetry frame a thin blue tick, each voice message green, the SSDV packets orange. */
function friseGenesis(x, w, h) {
  const G = P.genesis || { tlm: [], ssdv: [] };
  // Between the marks and the digital zones' strip (its label stays readable).
  x.fillStyle = '#7FD0FF'; G.tlm.forEach(f => x.fillRect(tx(f.t, w) - 1, 34, 2, 9));
  // Each SSDV packet at the time it was heard (a strip from first to last when their times are not known).
  x.fillStyle = '#FF8A1F'; G.ssdv.forEach(s => { if (s.recu && s.recu.length) s.recu.forEach(r => x.fillRect(tx(r[0], w) - 1, 57, 2, 8));
    else x.fillRect(tx(s.de, w), 58, Math.max(3, tx(s.a, w) - tx(s.de, w)), 4); });
  x.fillStyle = '#C3F25C'; (P.voix || []).forEach(v => x.fillRect(tx(v.de, w), 34, Math.max(3, tx(v.de + v.duree * 1000, w) - tx(v.de, w)), 9));
}
// ------------------------------------------------------------ « Données du passage » (SatMe-PC)
// Everything a GENESIS satellite sent during the pass, at a glance over the replay's view: the SSDV picture large (it
// grows packet by packet as the replay goes, as it did on the air; a click enlarges it), every telemetry frame's
// values by kind with their units (a column per frame, the latest heard lit; a small curve when they vary), the BBS
// messages, the voice messages with what was written down. Only its two columns scroll.
let loupeS = null;
function aDonnees() { const G = P && P.genesis; return !!(G && (G.tlm.length || G.ssdv.length)) || !!(P && P.voix && P.voix.length); }
function compteursG() {
  const G = P.genesis || { tlm: [], ssdv: [] }, c = G.compteurs || {};
  return { trames: c.trames != null ? c.trames : G.tlm.length, types: c.types || 0, paquets: c.paquets || 0, nouveaux: c.nouveaux || 0,
    images: G.ssdv.length, voix: (P.voix || []).length, debit: c.debit || '' };
}
function texteCompteurs() {
  const c = compteursG();
  return [c.trames ? tf('g_c_trames', c.trames) : '', c.paquets ? tf('g_c_paquets', c.paquets) : '', c.voix ? tf('g_c_voix', c.voix) : ''].filter(x => x).join(' · ');
}
function pucesCompteurs() {
  const c = compteursG(), l = [];
  if (c.trames) l.push(el('span', { class: 'puceD tlm', text: tf('g_c_trames', c.trames) + (c.types ? ' · ' + tf('g_c_types', c.types) : '') }));
  if (c.paquets) l.push(el('span', { class: 'puceD ssdv', text: tf('g_c_paquets', c.paquets) + ' · ' + tf('g_c_nouveaux', c.nouveaux) }));
  if (c.voix) l.push(el('span', { class: 'puceD voix', text: tf('g_c_voix', c.voix) }));
  if (c.debit) l.push(el('span', { class: 'puceD', text: tf('g_c_debit', c.debit) }));
  return l;
}
function majOngletDonnees() {
  const ok = !!P && aDonnees(), n = ok ? compteursG() : null;
  ['oDonnees', 'bDonnees'].forEach(id => { const b = g(id); if (!b) return;
    b.style.display = ok ? '' : 'none';
    if (ok) b.textContent = '📡 ' + T.g_onglet + ' · ' + (n.trames + n.paquets + n.voix); });
  const bd = g('bDonnees'); if (bd) bd.classList.toggle('actif', onglet === 'donnees');
}
/** Back to the sky, the map or the globe: the data tab left for the moments. */
function quitteDonnees() { if (onglet === 'donnees') { onglet = 'moments'; panneau(); } }
function montreDonnees(v) {
  const o = g('vueDonnees'); if (!o) return;
  const montre = !!v && !!P && aDonnees();
  o.style.display = montre ? 'flex' : 'none';
  if (montre) dessineDonnees();
}
/** The side panel of the data tab: the counts, the voice messages (to hear and write down), the frames one by one. */
function panneauDonnees(p) {
  p.appendChild(titreBloc(T.g_d_titre));
  p.appendChild(el('div', { class: 'aide', text: T.g_d_aide }));
  p.appendChild(el('div', { class: 'rangee' }, pucesCompteurs()));
  if (P.voix && P.voix.length) {
    p.appendChild(el('div', { class: 'aide', text: T.voix_titre, title: T.voix_aide, style: 'margin-top:8px' }));
    p.appendChild(el('div', { id: 'voixBloc' }));
    dessineVoix();
  }
  if (P.genesis && (P.genesis.tlm.length || P.genesis.ssdv.length) || P.relire) panneauGenesis(p, true);
}
/** The packets of picture [s] shown at [tt]: the earlier passes', this pass's heard by then, the time of its last. */
function ssdvEtat(s, tt) {
  const r = s.recu || [], vus = new Set(s.avant || []); let n = 0, der = null;
  for (const x of r) { if (x[0] <= tt) { n++; der = x[0]; vus.add(x[1]); } else break; }
  // [tous]: each packet once (one held before and heard again counts once).
  return { ici: n, avant: (s.avant || []).length, tous: vus.size, t: der, vient: der != null && tt - der < 1500 };
}
/** The picture as the pass showed it at [tt] (the same address as long as no packet comes: kept by the browser). */
function ssdvSrc(s, tt) {
  if (!s.recu) return url('/ssdv', { img: s.cle, v: s.recus });
  const e = ssdvEtat(s, tt);
  return url('/ssdv', { img: s.cle, id: P.id, t: e.t != null ? e.t : (s.recu.length ? s.recu[0][0] - 1 : P.de) });
}
/** [img] shown [src] once loaded (no blank between two states of the picture). */
function chargeImg(img, src) {
  if (!img || img.dataset.src === src) return;
  img.dataset.src = src;
  const i = new Image(); i.onload = () => { if (img.dataset.src === src) img.src = src; }; i.src = src;
}
function texteInstant(s, tt) {
  if (!s.recu) return texteSsdv(s);
  const e = ssdvEtat(s, tt);
  if (!e.ici && s.recu.length && tt < s.recu[0][0]) return tf('g_attente', hms(s.recu[0][0])) + (e.avant ? ' · ' + tf('g_instant', hms(tt), e.avant, 0, s.total || '?') : '');
  return tf('g_instant', hms(tt), e.tous, e.ici, s.total || '?');
}
/** A picture enlarged over the whole page (it goes on growing with the replay); a click closes it. */
function loupe(s) {
  let l = g('loupe');
  if (!l) { l = el('div', { id: 'loupe', onclick: () => { l.style.display = 'none'; loupeS = null; } }, [el('img', { alt: '' }), el('div')]); document.body.appendChild(l); }
  loupeS = s; l.style.display = 'flex'; majLoupe();
}
function majLoupe() {
  const l = g('loupe'); if (!l || !loupeS || l.style.display === 'none' || !P) return;
  chargeImg(l.querySelector('img'), ssdvSrc(loupeS, t));
  l.querySelector('div').textContent = T.g_ssdv + ' · ' + (loupeS.titre || loupeS.cle) + ' · ' + texteInstant(loupeS, t) + ' — ' + T.g_legende_img;
}
function nombreD(v, u) { return v == null ? '—' : nombreG(v, u); }
/** A small curve of a value along the pass's frames (numbers only; nothing when it does not vary). */
function petiteCourbe(vs) {
  const ok = vs.map(x => x == null ? null : +x), n = ok.filter(x => x != null);
  if (n.length < 2) return el('span');
  const mn = Math.min.apply(null, n), mx = Math.max.apply(null, n);
  if (mx === mn) return el('span', { class: 'aide', text: '=' });
  const W = 64, H = 16, d = [];
  ok.forEach((x, i) => { if (x == null) return; d.push((d.length ? 'L' : 'M') + (i / (ok.length - 1) * W).toFixed(1) + ' ' + (H - 2 - (x - mn) / (mx - mn) * (H - 4)).toFixed(1)); });
  const c = sv('svg', { viewBox: '0 0 ' + W + ' ' + H, width: W, height: H });
  c.appendChild(sv('path', { d: d.join(' '), fill: 'none', stroke: '#7FD0FF', 'stroke-width': 1.4 }));
  return c;
}
/** One kind of frame: a column per frame (its time, a click goes there), a row per value with its unit, its curve. */
function carteGroupe(gr) {
  const c = el('div', { class: 'dCarte', 'data-g': '1' });
  c.appendChild(el('h4', {}, [document.createTextNode(gr.nom), el('span', { text: tf('g_trames', gr.n) + (gr.horloge != null ? ' · ' + tf('g_horloge', horlogeG(gr.horloge)) : '') })]));
  const tete = el('tr', {}, [el('th', { class: 'l', text: T.g_champ })].concat(gr.t.map(tt => el('th', { text: hms(tt), title: T.g_aide, onclick: () => cherche(tt - 1000) })),
    gr.t.length > 1 ? [el('th', { text: T.g_courbe })] : []));
  const lignes = gr.champs.map(ch => el('tr', {}, [el('td', { class: 'l', text: ch.l + (ch.u ? ' (' + ch.u + ')' : '') })].concat(
    gr.t.map((_, i) => el('td', { class: 'v', text: ch.x[i] != null ? ch.x[i] : nombreD(ch.v[i], '') }))),
    gr.t.length > 1 ? [el('td', { class: 'c' }, [petiteCourbe(ch.v)])] : []));
  c.appendChild(el('div', { class: 'dTab' }, [el('table', { class: 'tlmT' }, [el('thead', {}, [tete]), el('tbody', {}, lignes)])]));
  if (gr.serie) c.appendChild(courbeG(gr.serie));
  c._t = gr.t;
  return c;
}
function carteImage(s) {
  const c = el('div', { class: 'dCarte' });
  c.appendChild(el('h4', {}, [document.createTextNode(T.g_ssdv + ' · ' + (s.titre || s.cle)), el('span', { text: (s.largeur ? s.largeur + '×' + s.hauteur + ' · ' : '') + texteSsdv(s) })]));
  const im = el('img', { class: 'dImg', alt: '', title: T.g_loupe_aide, onclick: () => loupe(s) });
  im._s = s;
  c.appendChild(im);
  c.appendChild(el('div', { class: 'aide dInstant', text: texteInstant(s, t) }));
  c.appendChild(bandeG(s));
  c.appendChild(el('div', { class: 'aide', text: tf('g_ici', (s.ici || []).length, s.nouveaux || 0) + ' · ' + T.g_legende_img }));
  c.appendChild(el('div', { class: 'rangee' }, [el('button', { class: 'discret', text: '⤢ ' + T.g_agrandir, onclick: () => loupe(s) }),
    el('a', { class: 'discret', href: url('/ssdv', { img: s.cle, v: s.recus }), target: '_blank', text: T.g_entiere })]));
  chargeImg(im, ssdvSrc(s, t));
  return c;
}
function carteVoix() {
  const c = el('div', { class: 'dCarte' });
  c.appendChild(el('h4', {}, [document.createTextNode(T.voix_titre), el('span', { text: tf('g_c_voix', P.voix.length) })]));
  P.voix.forEach(v => {
    const a = el('audio', { preload: 'none', src: url('/voix', { nom: v.nom }) }); a.style.display = 'none';
    const b = el('button', { class: 'discret', text: '▶ ' + T.g_ecouter, onclick: () => { if (a.paused) { a.play().catch(() => {}); b.textContent = '⏸ ' + T.pause; } else { a.pause(); b.textContent = '▶ ' + T.g_ecouter; } } });
    a.addEventListener('ended', () => { b.textContent = '▶ ' + T.g_ecouter; });
    const tx = el('div', { class: 'tx' }, [el('div', {}, [el('b', { class: 'h', text: hms(v.de) + ' ', style: 'cursor:pointer', onclick: () => cherche(v.de - 1000) }),
      v.texte ? el('q', { text: v.texte }) : el('span', { class: 'aide', text: T.g_pas_transcrit })])]);
    if (v.traduction) tx.appendChild(el('div', { class: 'aide', text: (v.langue ? v.langue + ' → ' : '') + v.traduction }));
    tx.appendChild(el('div', { class: 'aide', text: secondes(v.duree) + ' · ' + tf('voix_paquets', v.recus, v.recus + (v.manquants || []).length) }));
    const r = el('div', { class: 'voixD', 'data-de': v.de, 'data-a': v.de + v.duree * 1000 }, [b, tx, a]);
    c.appendChild(r);
  });
  return c;
}
function carteBbs(l) {
  const c = el('div', { class: 'dCarte' });
  c.appendChild(el('h4', {}, [document.createTextNode(T.g_bbs), el('span', { text: String(l.length) })]));
  c.appendChild(el('table', { class: 'tlmT', style: 'width:100%' }, l.map(b => el('tr', {}, [el('td', { class: 'v', text: hms(b.t) }), el('td', {}, [el('b', { text: b.de })]),
    el('td', { text: b.m, style: 'white-space:normal' }), el('td', { class: 'v', text: b.voix ? '♪ ' + b.voix : '' })]))));
  return c;
}
/** The data view built for the pass shown. */
function dessineDonnees() {
  const o = g('vueDonnees'); if (!o || !P) return;
  o.innerHTML = '';
  const G = P.genesis || { tlm: [], ssdv: [], groupes: [], bbs: [] };
  o.appendChild(el('div', { class: 'dTete' }, [el('b', { text: T.g_d_titre }), el('span', { class: 'aide', text: P.sat + ' · ' + jour(P.de) })]
    .concat(pucesCompteurs()).concat([el('button', { class: 'discret fermer', text: '✕ ' + T.g_fermer, onclick: quitteDonnees })])));
  const gauche = el('div', { class: 'dCol' }), droite = el('div', { class: 'dCol', id: 'dTlm' });
  G.ssdv.forEach(s => gauche.appendChild(carteImage(s)));
  if (P.voix && P.voix.length) gauche.appendChild(carteVoix());
  if (G.bbs && G.bbs.length) gauche.appendChild(carteBbs(G.bbs));
  (G.groupes || []).forEach(gr => droite.appendChild(carteGroupe(gr)));
  if (!(G.groupes || []).length) droite.appendChild(el('p', { class: 'aide', text: G.tlm.length ? '' : T.g_aucune }));
  // Nothing on the left (telemetry only): the frames take the whole width.
  const corps = el('div', { class: 'dCorps' }, gauche.childNodes.length ? [gauche, droite] : [droite]);
  if (!gauche.childNodes.length) corps.style.gridTemplateColumns = '1fr';
  o.appendChild(corps);
  o.dataset.cle = '';
  majDonnees();
}
/** As the replay goes: each picture grown by the packets heard by now, the latest frame of each kind lit, the voice being said. */
function majDonnees() {
  majLoupe();
  const o = g('vueDonnees'); if (!o || o.style.display === 'none' || !P) return;
  o.querySelectorAll('img.dImg').forEach(im => { if (im._s) { chargeImg(im, ssdvSrc(im._s, t)); const x = im.parentNode.querySelector('.dInstant'); if (x) x.textContent = texteInstant(im._s, t); } });
  o.querySelectorAll('.dCarte[data-g]').forEach(c => {
    const ts = c._t || []; let k = -1; ts.forEach((tt, i) => { if (tt <= t) k = i; });
    if (c.dataset.k === String(k)) return; c.dataset.k = String(k);
    c.querySelectorAll('tr').forEach(r => Array.from(r.children).forEach((td, j) => td.classList.toggle('ici', k >= 0 && j === k + 1)));
  });
  o.querySelectorAll('.voixD').forEach(r => r.classList.toggle('ici', t >= +r.dataset.de && t < +r.dataset.a));
}
// ------------------------------------------------------------ a pass from nothing, and what it holds
// Times typed in local time; sent as milliseconds.
function versLocal(tt) { const d = new Date(tt); return d.getFullYear() + '-' + p2(d.getMonth() + 1) + '-' + p2(d.getDate()) + 'T' + p2(d.getHours()) + ':' + p2(d.getMinutes()) + ':' + p2(d.getSeconds()); }
function depuisLocal(i) { const x = new Date(i.value).getTime(); return isNaN(x) ? null : x; }
function heure(tt) { return el('input', { type: 'datetime-local', step: '1', value: versLocal(tt) }); }
async function envoie(r, prm, corps) {
  const x = await fetch(url(r, prm), { method: 'POST', body: corps || '' });
  if (x.status === 403) { porte(); throw 'session'; }
  return x.json();
}
async function nouveau() {
  arrete(); P = null; S = null; dessineListe();
  const v = g('vue'); v.innerHTML = '';
  const sat = el('select'), pas = el('select'), aos = heure(Date.now() - 3600000), los = heure(Date.now() - 3000000);
  const heures = el('div', { class: 'colonnes', style: 'display:none' }, [el('span', { class: 'aide', text: T.n_aos }), aos, el('span', { class: 'aide', text: T.n_los }), los]);
  const msg = el('span', { class: 'aide' });
  let liste = [];
  async function chargePassages() {
    const j = await lire('/nouveau/passages', { catnum: sat.value }); liste = j.passages || [];
    pas.innerHTML = '';
    liste.forEach((q, i) => pas.appendChild(el('option', { value: i, text: jour(q.aos) + ' · ' + duree(q.los - q.aos) + ' · ' + q.elMax + '°' })));
    pas.appendChild(el('option', { value: -1, text: liste.length ? T.n_autre : T.n_aucun }));
    choix();
  }
  function choix() {
    const q = liste[+pas.value]; heures.style.display = q ? 'none' : '';
    if (q) { aos.value = versLocal(q.aos); los.value = versLocal(q.los); }
  }
  sat.addEventListener('change', chargePassages); pas.addEventListener('change', choix);
  v.appendChild(el('div', { class: 'entete' }, [el('span', { class: 's', text: T.n_titre })]));
  v.appendChild(el('p', { class: 'aide', text: T.n_aide }));
  v.appendChild(el('div', { class: 'colonnes' }, [el('span', { class: 'aide', text: T.n_sat }), sat, el('span', { class: 'aide', text: T.n_passage }), pas]));
  v.appendChild(heures);
  v.appendChild(el('div', { class: 'rangee' }, [el('button', { class: 'primaire', text: T.n_creer, onclick: async () => {
    const a = depuisLocal(aos), b = depuisLocal(los); if (a == null || b == null) return;
    msg.textContent = T.n_envoi;
    const j = await envoie('/nouveau/cree', { catnum: sat.value, aos: a, los: b });
    if (!j.ok) { msg.textContent = j.erreur || T.echec; return; }
    const l = await lire('/liste'); passages = l.passages;
    onglet = 'ajouter'; ouvre(j.id);
  } }), msg]));
  const sats = await lire('/nouveau/satellites');
  sats.forEach(s => sat.appendChild(el('option', { value: s.catnum, text: s.nom })));
  const iss = sats.find(s => s.catnum === 25544); if (iss) sat.value = '25544';
  chargePassages();
}
function panneauAjouter(p) {
  // Done: said where it stays seen (the panel is drawn again with the pass), the pass and the list read again.
  const fin = async (j, msg, quoi) => {
    if (!j.ok) { msg.textContent = j.erreur || tf('n_echec', j.raison || '?'); msg.style.color = 'var(--ambre)'; return; }
    ajoutFait = (quoi ? quoi + ' — ' : '') + T.n_fait + ' · ' + hms(Date.now()).slice(0, 5);
    const l = await lire('/liste'); passages = l.passages; rechargeEditeur();
  };
  if (ajoutFait) p.appendChild(el('div', { class: 'rangee', style: 'color:var(--vert);font-weight:700', text: '✓ ' + ajoutFait }));
  // A contact, at its time: where the sound is paused, else the middle of the pass; the mode the pass's (auto).
  const call = el('input', { placeholder: T.n_call, style: 'text-transform:uppercase;width:9em', autocomplete: 'off' }), loc = el('input', { placeholder: T.n_loc, style: 'text-transform:uppercase;width:5em' });
  const md = el('select', {}, [['', T.n_mode_auto]].concat(['FM', 'USB', 'LSB', 'CW', 'DATA'].map(m => [m, m])).map(([v, l]) => el('option', { value: v, text: l })));
  const tq = heure(heureContact()), m1 = el('span', { class: 'aide' }), qui = el('div', { class: 'aide' }), props = el('div', { class: 'rangee' });
  // The reports both ways (59 to start with) and a comment, as in the carnet.
  const rs = el('input', { value: '59', title: T.n_rs, style: 'width:3.5em' }), rr = el('input', { value: '59', title: T.n_rr, style: 'width:3.5em' });
  const note = el('input', { placeholder: T.n_note, style: 'flex:1;min-width:10em' });
  champHeureQso = tq; heureTouchee = false;
  tq.addEventListener('input', () => { heureTouchee = true; });
  // Who it is, as the carnet finds it: the log's predictions as typed, then QRZ; its square unless typed for this very callsign.
  let nm = '', qth = '', locPour = '', minuteur = null, minuteurQrz = null;
  const baseInd = c => { const p = c.toUpperCase().split('/'); return p.reduce((a, b) => b.length > a.length ? b : a, ''); };
  const api = (r, prm) => { const q = new URLSearchParams(prm || {}); q.set('cle', cle); return base + '/api/' + r + '?' + q.toString(); };
  const metLoc = (l, c) => { if (!l || call.value.indexOf('/') >= 0) return; if (loc.value.trim() && locPour === c) return; loc.value = l; locPour = c; };
  loc.addEventListener('input', () => { locPour = baseInd(call.value.trim()); });
  const prend = p => { call.value = p.c; nm = p.nm || ''; metLoc(p.l, baseInd(p.c)); props.innerHTML = ''; qui.textContent = [p.nm, p.l, '×' + p.n].filter(x => x).join(' · '); cherche(); };
  function cherche() {
    clearTimeout(minuteur); clearTimeout(minuteurQrz);
    const saisie = call.value.trim(), c = baseInd(saisie);
    minuteur = setTimeout(async () => {
      let j = null; try { j = await (await fetch(api('carnet/propositions', { c: saisie }))).json(); } catch (x) { return; }
      if (call.value.trim() !== saisie) return;
      props.innerHTML = '';
      (j.propositions || []).filter(p => p.c !== saisie.toUpperCase()).slice(0, 4).forEach(p =>
        props.appendChild(el('button', { class: 'discret', text: p.c + (p.l ? ' · ' + p.l : ''), title: [p.nm, p.sat ? T.n_dernier + ' ' + p.sat : ''].filter(x => x).join(' · '), onclick: () => prend(p) })));
    }, 150);
    if (c.length < 4 || !/[0-9]/.test(c)) return;
    minuteurQrz = setTimeout(async () => {
      let f = null; try { f = await (await fetch(api('qrz', { c: c }))).json(); } catch (x) { return; }
      if (baseInd(call.value.trim()) !== c || !f || !f.ok) { if (f && f.erreur && baseInd(call.value.trim()) === c) qui.textContent = f.erreur; return; }
      nm = [f.prenom, f.nom].filter(x => x).join(' ') || f.nom || ''; qth = f.qth || '';
      qui.textContent = [nm, f.qth, f.pays, f.km != null ? f.km + ' km' : ''].filter(x => x).join(' · ') + ' (QRZ)';
      metLoc(f.carre, c);
    }, 600);
  }
  call.addEventListener('input', () => { nm = ''; qth = ''; qui.textContent = ''; cherche(); });
  p.appendChild(el('div', { class: 'aide', text: T.n_contact }));
  p.appendChild(el('div', { class: 'rangee' }, [call, loc, md]));
  p.appendChild(props); p.appendChild(qui);
  p.appendChild(el('div', { class: 'rangee' }, [el('span', { class: 'aide', text: T.n_rs }), rs, el('span', { class: 'aide', text: T.n_rr }), rr, note]));
  async function enregistre() {
    if (!call.value.trim()) { m1.textContent = T.n_indicatif; call.focus(); return; }
    m1.textContent = T.n_envoi;
    const tc = depuisLocal(tq);
    fin(await envoie('/nouveau/contact', { id: P.id, c: call.value.trim(), l: loc.value.trim(), md: md.value, nm: nm, qth: qth,
      rs: rs.value.trim(), rr: rr.value.trim(), n: note.value.trim(), t: tc || '' }), m1,
      call.value.trim().toUpperCase() + (tc ? ' ' + hms(tc) : '') + ' · ' + T.n_carnet);
  }
  // Enter saves, from any field of the contact (the callsign first of all).
  [call, loc, rs, rr, note, tq].forEach(c => c.addEventListener('keydown', ev => { if (ev.key === 'Enter') { ev.preventDefault(); enregistre(); } }));
  p.appendChild(el('div', { class: 'rangee' }, [tq, el('button', { class: 'discret', text: T.n_envoyer, onclick: enregistre }), m1]));
  // Back on the tab after a contact: the callsign field ready for the next one.
  if (ajoutFait) setTimeout(() => call.focus(), 0);
  // Its recording, from when it started.
  const fs = el('input', { type: 'file', accept: '.wav,.mp3,audio/wav,audio/mpeg' }), ts = heure(P.de), m2 = el('span', { class: 'aide' });
  p.appendChild(el('div', { class: 'aide', text: T.n_son, style: 'margin-top:10px' }));
  p.appendChild(el('div', { class: 'rangee' }, [fs]));
  p.appendChild(el('div', { class: 'rangee' }, [ts, el('button', { class: 'discret', text: T.n_envoyer, onclick: async () => {
    const f = fs.files[0]; if (!f) return;
    m2.textContent = T.n_envoi;
    fin(await envoie('/nouveau/son', { id: P.id, nom: f.name, t: depuisLocal(ts) || '' }, f), m2, f.name);
  } }), m2]));
  // Its pictures, received at a time (each next one ten seconds later).
  const fi = el('input', { type: 'file', accept: 'image/png,image/jpeg', multiple: 'multiple' }), ti = heure((P.de + P.a) / 2);
  const mo = el('input', { placeholder: T.n_mode, style: 'width:8em' }), m3 = el('span', { class: 'aide' });
  p.appendChild(el('div', { class: 'aide', text: T.n_images, style: 'margin-top:10px' }));
  p.appendChild(el('div', { class: 'rangee' }, [fi]));
  p.appendChild(el('div', { class: 'rangee' }, [ti, mo, el('button', { class: 'discret', text: T.n_envoyer, onclick: async () => {
    const l = [...fi.files]; if (!l.length) return;
    const t0 = depuisLocal(ti) || ((P.de + P.a) / 2);
    let j = { ok: true };
    for (let i = 0; i < l.length && j.ok; i++) { m3.textContent = T.n_envoi + ' ' + (i + 1) + '/' + l.length; j = await envoie('/nouveau/image', { id: P.id, t: Math.round(t0 + i * 10000), mode: mo.value.trim() }, l[i]); }
    fin(j, m3, l.length + ' image(s)');
  } }), m3]));
}
// What was just added, said at the top of the Add tab (its panel is drawn again); forgotten with another pass.
let ajoutFait = '';
// The contact's time field: it follows the sound where it is paused, until typed in.
let champHeureQso = null, heureTouchee = false;
function heureContact() { return !joue && P && t > P.de && t <= P.a + 60000 ? t : (P.de + P.a) / 2; }
function majHeureContact() {
  if (!champHeureQso || heureTouchee || joue || onglet !== 'ajouter' || !document.body.contains(champHeureQso)) return;
  const v = versLocal(heureContact()); if (champHeureQso.value !== v) champHeureQso.value = v;
}
// ------------------------------------------------------------ the pass's SSTV pictures and the report's panels
// Kept with the pass (its file on the station), the same for the video, the GIF, the picture and the replay:
// which version of each picture (as received by default), « corrigée » written or not, the report's panels
// laid over the view (placed with the mouse, in shares of the view as the SSTV picture) or cards of their own.
let SS = null, tourVersion = 0, tourEl = 0, attenteFusion = 0;
async function chargeSstv() {
  if (!P) return; const id = P.id;
  try { const j = await lire('/sstv', { id: id }); if (!P || P.id !== id || !j.ok) return; SS = j; } catch (e) { return; }
  if (onglet === 'fabriquer') dessineSstvChoix();
  majElements();
}
async function choixSstv(prm) {
  if (!P) return; const id = P.id;
  let j = null; try { j = await envoie('/sstv/choix', Object.assign({ id: id }, prm)); } catch (e) { return; }
  if (!j || !j.ok || !P || P.id !== id) return;
  SS = j;
  if (prm.quoi !== 'element') { tourVersion++; imageVue = ''; }
  if (prm.quoi === 'plan') tourEl++;
  if (prm.quoi !== 'element' || prm.cadre === undefined) dessineSstvChoix();
  majElements(); majSstv(); maj();
}
function libVersion(v) { return { auto: T.v_auto, recue: T.v_recue, corrigee: T.v_corrigee, fusion: T.v_fusion }[v] || v; }
function dessineSstvChoix() {
  const z = g('blocSstv'); if (!z) return; z.innerHTML = '';
  if (!SS) return;
  const a = el('div', { class: 'bloc versions' });
  a.appendChild(el('div', { class: 'aide', style: 'font-weight:700;color:var(--clair)', text: T.sstv_titre }));
  if (!SS.images.length) a.appendChild(el('div', { class: 'aide', text: T.sstv_aucune }));
  else {
    const d = el('select', { onchange: ev => choixSstv({ quoi: 'defaut', v: ev.target.value }) },
      ['auto', 'recue', 'corrigee', 'fusion'].map(v => el('option', { value: v, text: libVersion(v) })));
    d.value = SS.defaut;
    a.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.sstv_defaut }), d]));
    SS.images.forEach(im => {
      // Only the versions there are, each with its mark.
      const s = el('select', { onchange: ev => choixSstv({ quoi: 'image', f: im.f, v: ev.target.value }) },
        [el('option', { value: '', text: T.v_passage + ' · ' + libVersion(SS.defaut) }), el('option', { value: 'auto', text: T.v_auto })].concat(
          im.versions.map(v => el('option', { value: v.v, text: libVersion(v.v) + (v.note >= 0 ? ' · ' + tf('v_note', v.note) : '') }))));
      // A version chosen once and gone since: still offered, so the choice shows.
      if (im.choix && ![...s.options].some(o => o.value === im.choix)) s.appendChild(el('option', { value: im.choix, text: libVersion(im.choix) }));
      s.value = im.choix || '';
      const kids = [el('img', { src: url('/vignette', { f: im.f, w: 160, id: P.id, n: tourVersion }), loading: 'lazy' }),
        el('span', { class: 'h', text: hms(im.t) }), el('span', { class: 'x', text: im.mode }), s,
        el('span', { class: 'x', text: '→ ' + libVersion(im.montre) + (im.montreNote >= 0 ? ' · ' + tf('v_note', im.montreNote) : '') + (im.repli ? ' · ' + T.repli : '') })];
      if (im.reunirAvec) kids.push(el('button', { class: 'discret', text: T.reunir, title: T.reunir_aide, onclick: ev => reunir(im.f, ev.target) }));
      if (im.fusionPossible) kids.push(el('button', { class: 'discret', text: SS.enCours ? T.fusion_en_cours : T.creer_fusion, onclick: ev => fusionner(im.f, ev.target) }));
      a.appendChild(el('div', { class: 'vi' }, kids));
    });
    const c = el('input', { type: 'checkbox' }); c.checked = !!SS.marque;
    c.addEventListener('change', () => choixSstv({ quoi: 'marque', v: c.checked ? '1' : '0' }));
    a.appendChild(el('label', { class: 'rangee', title: T.marque_aide }, [c, el('span', { text: T.marque_traitees })]));
    a.appendChild(el('div', { class: 'aide', text: T.sstv_aide }));
  }
  z.appendChild(a);
  const b = el('div', { class: 'bloc' });
  b.appendChild(el('div', { class: 'aide', style: 'font-weight:700;color:var(--clair)', text: T.el_titre }));
  b.appendChild(el('div', { class: 'aide', text: SS.evenement ? tf('el_evenement', SS.evenement.nom) : T.el_sans_evenement }));
  // The event's days: all its passes animated on the globe (SatMe-PC).
  if (window.SATME_PC && SS.evenement && SS.evenement.de) b.appendChild(el('button', { class: 'discret', text: T.s_evenement,
    onclick: () => construitSession({ sat: SS.evenement.sat || P.sat, de: SS.evenement.de, a: SS.evenement.a, lance: true }) }));
  const c2 = el('div', { class: 'colonnes' });
  SS.elements.forEach(x => {
    const caseEl = (cle, lib) => { const k = el('input', { type: 'checkbox' }); k.checked = !!x[cle]; k.disabled = !x.dispo;
      k.addEventListener('change', () => { const q = { quoi: 'element', k: x.k }; q[cle] = k.checked ? '1' : '0'; choixSstv(q); });
      return el('label', {}, [k, document.createTextNode(' ' + lib)]); };
    c2.appendChild(el('div', { class: 'rangee', title: x.dispo ? '' : T.el_absent }, [el('span', { text: x.nom, style: x.dispo ? '' : 'color:var(--gris)' }),
      caseEl('incruste', T.el_incruste), caseEl('carte', T.el_carte)].concat(x.dispo ? [] : [el('span', { class: 'aide', text: T.el_absent })])));
  });
  b.appendChild(c2);
  if (SS.plans.length && SS.dessin) {
    const pl = el('select', { onchange: ev => choixSstv({ quoi: 'plan', v: ev.target.value }) },
      [el('option', { value: '', text: T.el_plan_auto })].concat(SS.plans.map(x => el('option', { value: x.id, text: x.nom }))));
    pl.value = SS.plan || '';
    b.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.el_plan }), pl]));
  } else if (!SS.dessin) b.appendChild(el('div', { class: 'aide', text: T.el_simple }));
  b.appendChild(el('div', { class: 'aide', text: T.el_aide }));
  z.appendChild(b);
}
// « Réunir »: this partial picture and the next are one, put back together (the gallery's own action).
async function reunir(f, bouton) {
  if (!P) return;
  bouton.disabled = true; bouton.textContent = T.reunion_en_cours;
  try { await envoie('/sstv/reunir', { id: P.id, f: f }); } catch (e) {}
  await chargeSstv(); tourVersion++; imageVue = ''; dessineSstvChoix(); maj();
}
async function fusionner(f, bouton) {
  if (!P) return;
  bouton.disabled = true; bouton.textContent = T.fusion_en_cours;
  try { await envoie('/sstv/fusionner', { id: P.id, f: f }); } catch (e) {}
  // Done in the background: read again until the station says it is over.
  clearTimeout(attenteFusion);
  const suite = async n => { await chargeSstv(); if (SS && SS.enCours && n < 60) attenteFusion = setTimeout(() => suite(n + 1), 1500); else { tourVersion++; imageVue = ''; dessineSstvChoix(); maj(); } };
  attenteFusion = setTimeout(() => suite(0), 1200);
}
// The panels over the view: where the file puts them, the view being the SSTV picture's.
function placeEl(c, x, w, h) {
  const l = Math.min(Math.max(x.min, Math.min(0.9, c.l)) * w, h * x.ratio), lh = l / x.ratio;
  return { x: Math.max(0, Math.min(w - l, c.x * w)), y: Math.max(0, Math.min(h - lh, c.y * h)), l: l, h: lh };
}
function majElements() {
  const e = g('ecran'); if (!e) return;
  const v = onglet === 'fabriquer' && SS ? vueSstv() : null;
  const voulus = v ? SS.elements.filter(x => x.incruste && x.dispo) : [];
  [...e.querySelectorAll('.cadreEl')].forEach(o => { if (!voulus.some(x => x.k === o.dataset.k)) o.remove(); });
  voulus.forEach(x => {
    let o = e.querySelector('.cadreEl[data-k="' + x.k + '"]');
    if (!o) { o = el('div', { class: 'cadreEl', 'data-k': x.k, title: x.nom + ' — ' + T.sstv_cadre_aide }, [el('img', { alt: x.nom }),
      el('button', { class: 'auto discret', text: T.sstv_auto }), el('div', { class: 'poignee' })]); e.appendChild(o); installeEl(o); }
    const src = url('/sstv/element.svg', { id: P.id, k: x.k, n: tourEl });
    if (o.dataset.src !== src) { o.firstChild.src = src; o.dataset.src = src; }
    const c = lisCadre(x.cadre) || lisCadre(x.defaut), r = placeEl(c, x, v.w, v.h);
    Object.assign(o.style, { left: (v.x + r.x) + 'px', top: (v.y + r.y) + 'px', width: r.l + 'px', height: r.h + 'px' });
    o.classList.toggle('manuel', !!x.cadre);
  });
}
function installeEl(o) {
  let pres = null;
  const x = () => SS && SS.elements.find(y => y.k === o.dataset.k);
  const garde = c => { const k = x(); if (!k) return; k.cadre = c ? texteCadre(c) : ''; majElements(); };
  const envoi = () => { const k = x(); if (k) choixSstv({ quoi: 'element', k: k.k, cadre: k.cadre || 'auto' }); };
  const borne = (c, k, v) => { const r = placeEl(c, k, v.w, v.h); return { x: r.x / v.w, y: r.y / v.h, l: r.l / v.w }; };
  const ici = (k, v) => placeEl(lisCadre(k.cadre) || lisCadre(k.defaut), k, v.w, v.h);
  o.addEventListener('pointerdown', ev => {
    if (ev.target.classList.contains('auto')) return;
    ev.preventDefault(); ev.stopPropagation(); const v = vueSstv(), k = x(); if (!v || !k) return;
    o.setPointerCapture(ev.pointerId); o.classList.add('prise');
    pres = { x: ev.clientX, y: ev.clientY, r: ici(k, v), v: v, taille: ev.target.classList.contains('poignee') };
  });
  o.addEventListener('pointermove', ev => {
    const k = x(); if (!pres || !k) return; const dx = ev.clientX - pres.x, dy = ev.clientY - pres.y, r = pres.r, v = pres.v;
    const c = pres.taille ? { x: r.x / v.w, y: r.y / v.h, l: Math.max(r.l + dx, (r.h + dy) * k.ratio) / v.w }
      : { x: (r.x + dx) / v.w, y: (r.y + dy) / v.h, l: r.l / v.w };
    garde(borne(c, k, v));
  });
  const lache = () => { if (!pres) return; pres = null; o.classList.remove('prise'); envoi(); };
  o.addEventListener('pointerup', lache); o.addEventListener('pointercancel', lache);
  let minuteur = 0;
  o.addEventListener('wheel', ev => {
    ev.preventDefault(); const v = vueSstv(), k = x(); if (!v || !k) return;
    const r = ici(k, v), l = r.l * (ev.deltaY > 0 ? 1 / 1.1 : 1.1);
    garde(borne({ x: (r.x + (r.l - l) / 2) / v.w, y: (r.y + (r.h - l / k.ratio) / 2) / v.h, l: l / v.w }, k, v));
    clearTimeout(minuteur); minuteur = setTimeout(envoi, 300);
  }, { passive: false });
  o.querySelector('.auto').addEventListener('click', ev => { ev.stopPropagation(); garde(null); envoi(); });
}

// ------------------------------------------------------------ the sky
const CX = 220, CY = 220, R = 200;
function xy(az, elv) { const r = R * Math.max(0, 90 - elv) / 90, a = az * Math.PI / 180; return [CX + r * Math.sin(a), CY - r * Math.cos(a)]; }
function interpole(l, tt, i0, i1, angle) {
  if (!l.length) return null;
  if (tt <= l[0][0]) return l[0]; if (tt >= l[l.length - 1][0]) return l[l.length - 1];
  let i = 1; while (i < l.length && l[i][0] < tt) i++;
  const a = l[i - 1], b = l[i], f = (tt - a[0]) / Math.max(1, b[0] - a[0]);
  let d1 = b[i0] - a[i0]; if (angle && d1 > 180) d1 -= 360; if (angle && d1 < -180) d1 += 360;
  let d2 = b[i1] - a[i1]; if (!angle && d2 > 180) d2 -= 360; if (!angle && d2 < -180) d2 += 360;
  const r = a.slice(); r[0] = tt; r[i0] = angle ? (a[i0] + d1 * f + 360) % 360 : a[i0] + d1 * f; r[i1] = angle ? a[i1] + d2 * f : ((a[i1] + d2 * f + 540) % 360) - 180;
  return r;
}
function ptA(tt) { return interpole(P.pts, tt, 1, 2, true); }
function solA(tt) { return interpole(P.sol || [], tt, 1, 2, false); }
function chemin(l) { return l.map((q, i) => (i ? 'L' : 'M') + xy(q[0], q[1]).map(v => v.toFixed(1)).join(' ')).join(' '); }
function dessineCiel() {
  const c = g('ciel'); c.innerHTML = '';
  c.appendChild(sv('circle', { cx: CX, cy: CY, r: R, fill: '#101A23', stroke: '#2A3A47' }));
  [60, 30].forEach(e => c.appendChild(sv('circle', { cx: CX, cy: CY, r: R * (90 - e) / 90, fill: 'none', stroke: '#22303B' })));
  c.appendChild(sv('line', { x1: CX - R, y1: CY, x2: CX + R, y2: CY, stroke: '#22303B' }));
  c.appendChild(sv('line', { x1: CX, y1: CY - R, x2: CX, y2: CY + R, stroke: '#22303B' }));
  [['N', 0], ['E', 90], ['S', 180], ['W', 270]].forEach(([n, a]) => { const [x, y] = xy(a, -6); const tx = sv('text', { x: x, y: y + 5, fill: '#9AA7B4', 'font-size': 14, 'text-anchor': 'middle' }); tx.textContent = n; c.appendChild(tx); });
  if (P.prevue.length) c.appendChild(sv('path', { d: chemin(P.prevue), fill: 'none', stroke: '#3B5566', 'stroke-width': 2, 'stroke-dasharray': '6 6' }));
  c.appendChild(sv('path', { d: chemin(P.pts.map(q => [q[1], q[2]])), fill: 'none', stroke: 'rgba(63,224,200,.25)', 'stroke-width': 3 }));
  c.appendChild(sv('path', { id: 'suivi', fill: 'none', stroke: '#00E5FF', 'stroke-width': 4, 'stroke-linecap': 'round' }));
  P.marques.forEach(m => {
    const k = couleur(m);
    if (m.k === 'SSTV') {
      const l = P.pts.filter(q => q[0] >= m.de && q[0] <= m.a).map(q => [q[1], q[2]]);
      const a = ptA(m.de), b = ptA(m.a); if (a) l.unshift([a[1], a[2]]); if (b) l.push([b[1], b[2]]);
      c.appendChild(sv('path', { d: chemin(l), fill: 'none', stroke: COULHEX[k], 'stroke-width': 7, 'stroke-linecap': 'round', opacity: .85 }));
    } else {
      const q = ptA(m.de); if (!q) return; const [x, y] = xy(q[1], q[2]);
      c.appendChild(sv('circle', { cx: x, cy: y, r: 6, fill: COULHEX[k], stroke: '#0B1016', 'stroke-width': 2 }));
    }
  });
  c.appendChild(sv('circle', { id: 'sat', r: 9, fill: '#FFC21A', stroke: '#0B1016', 'stroke-width': 2 }));
}
function majCiel() {
  const l = P.pts.filter(q => q[0] <= t).map(q => [q[1], q[2]]); const q = ptA(t);
  if (q) l.push([q[1], q[2]]);
  g('suivi').setAttribute('d', l.length > 1 ? chemin(l) : '');
  if (q) { const [x, y] = xy(q[1], q[2]); g('sat').setAttribute('cx', x); g('sat').setAttribute('cy', y); }
}

// ------------------------------------------------------------ the map (tiles served by the phone)
let zc = 3, mcx = 0.5, mcy = 0.5, carteCadree = false;
const tuiles = new Map();
function wx(lon) { return (lon + 180) / 360; }
function wy(lat) { const l = Math.max(-85, Math.min(85, lat)) * Math.PI / 180; return (1 - Math.log(Math.tan(l) + 1 / Math.cos(l)) / Math.PI) / 2; }
function tuile(z, x, y) {
  const n = 1 << z, xw = ((x % n) + n) % n, k = z + '/' + xw + '/' + y;
  let i = tuiles.get(k);
  if (!i) { i = new Image(); i.onload = () => dessineCarte(); i.src = url('/tuile', { z: z, x: xw, y: y }); tuiles.set(k, i);
    if (tuiles.size > 400) tuiles.delete(tuiles.keys().next().value); }
  return i.complete && i.naturalWidth ? i : null;
}
function cadreCarte(w, h) {
  const pts = (P.sol || []).concat(P.solp || []).map(s => [s[1], s[2]]);
  if (P.qth) pts.push(P.qth);
  P.marques.forEach(m => { if (m.lat != null) pts.push([m.lat, m.lon]); });
  if (!pts.length) return;
  // The footprint at its largest, so the whole pass and its stations show.
  const alt = Math.max(...(P.sol || [[0, 0, 0, 400]]).map(s => s[3])), rho = Math.acos(6371 / (6371 + alt)) * 180 / Math.PI;
  let xs = pts.map(q => wx(q[1])), ys = pts.map(q => wy(q[0]));
  if (P.qth) { xs.push(wx(P.qth[1] - rho), wx(P.qth[1] + rho)); ys.push(wy(P.qth[0] + rho), wy(P.qth[0] - rho)); }
  const x0 = Math.min(...xs), x1 = Math.max(...xs), y0 = Math.min(...ys), y1 = Math.max(...ys);
  mcx = (x0 + x1) / 2; mcy = (y0 + y1) / 2;
  zc = Math.max(1, Math.min(9, Math.log2(Math.min(w / 256 / Math.max(1e-4, x1 - x0), h / 256 / Math.max(1e-4, y1 - y0)) * 0.9)));
}
function installeCarte() {
  const c = g('carte'); let pres = null;
  c.addEventListener('pointerdown', ev => {
    // A marker taken (within 9 px): it moves, no stretch is chosen.
    const zk = silMode ? silPris(ev.offsetX, c.clientWidth) : null;
    if (zk && !marqPris(ev.offsetX, c.clientWidth)) { c.setPointerCapture(ev.pointerId); silPrise = zk; ev.preventDefault(); return; }
    const mk = marqPris(ev.offsetX, c.clientWidth); if (mk) { c.setPointerCapture(ev.pointerId); marqPrise = mk; ev.preventDefault(); return; }
    c.setPointerCapture(ev.pointerId); pres = { x: ev.clientX, y: ev.clientY, cx: mcx, cy: mcy }; c.style.cursor = 'grabbing'; });
  c.addEventListener('pointermove', ev => {
    if (silPrise) { silBouge(silPrise, Math.round(tDeX(ev.offsetX, c.clientWidth))); return; }
    if (marqPrise) { marqBouge(marqPrise, Math.round(tDeX(ev.offsetX, c.clientWidth))); return; }
    c.style.cursor = marqPris(ev.offsetX, c.clientWidth) ? 'ew-resize' : '';
    if (!pres) return; const s = 256 * Math.pow(2, zc);
    mcx = pres.cx - (ev.clientX - pres.x) / s; mcy = Math.max(0, Math.min(1, pres.cy - (ev.clientY - pres.y) / s)); dessineCarte(); });
  c.addEventListener('pointerup', () => { pres = null; c.style.cursor = 'grab'; });
  c.addEventListener('wheel', ev => { ev.preventDefault(); const r = c.getBoundingClientRect(), s = 256 * Math.pow(2, zc);
    const mx = mcx + (ev.clientX - r.left - r.width / 2) / s, my = mcy + (ev.clientY - r.top - r.height / 2) / s;
    zc = Math.max(1, Math.min(16, zc + (ev.deltaY > 0 ? -0.35 : 0.35))); const s2 = 256 * Math.pow(2, zc);
    mcx = mx - (ev.clientX - r.left - r.width / 2) / s2; mcy = my - (ev.clientY - r.top - r.height / 2) / s2; dessineCarte(); }, { passive: false });
  c.addEventListener('dblclick', () => { carteCadree = false; dessineCarte(); });
}
function empreinte(lat, lon, rho) {
  const out = [], la = lat * Math.PI / 180, lo = lon * Math.PI / 180, d = rho * Math.PI / 180;
  for (let i = 0; i <= 72; i++) { const b = i * 5 * Math.PI / 180;
    const la2 = Math.asin(Math.sin(la) * Math.cos(d) + Math.cos(la) * Math.sin(d) * Math.cos(b));
    const lo2 = lo + Math.atan2(Math.sin(b) * Math.sin(d) * Math.cos(la), Math.cos(d) - Math.sin(la) * Math.sin(la2));
    out.push([la2 * 180 / Math.PI, ((lo2 * 180 / Math.PI + 540) % 360) - 180]); }
  return out;
}
const LIA_MONTEE = '#F07A1F', LIA_DESCENTE = '#14A89A';
const FTC_VIDE = [], FTC_COUL = { moi: '#E24B4B', qso: '#E0358F', cq: '#2FA862', x: '#6F7885' };
function dessineCarte() {
  const c = g('carte'); if (!c || c.style.display === 'none' || !P) return;
  const w = c.clientWidth, h = c.clientHeight, dpr = window.devicePixelRatio || 1;
  if (c.width !== Math.round(w * dpr) || c.height !== Math.round(h * dpr)) { c.width = Math.round(w * dpr); c.height = Math.round(h * dpr); }
  if (!carteCadree && w > 0) { cadreCarte(w, h); carteCadree = true; }
  const x = c.getContext('2d'); x.setTransform(dpr, 0, 0, dpr, 0, 0);
  x.fillStyle = '#AAD3DF'; x.fillRect(0, 0, w, h);
  const z = Math.max(0, Math.min(16, Math.floor(zc))), k = Math.pow(2, zc - z), ts = 256 * k, s = 256 * Math.pow(2, zc);
  const n = 1 << z, ox = w / 2 - mcx * s, oy = h / 2 - mcy * s;
  const tx0 = Math.floor(-ox / ts), tx1 = Math.floor((w - ox) / ts), ty0 = Math.max(0, Math.floor(-oy / ts)), ty1 = Math.min(n - 1, Math.floor((h - oy) / ts));
  for (let ty = ty0; ty <= ty1; ty++) for (let tx = tx0; tx <= tx1; tx++) { const i = tuile(z, tx, ty); if (i) x.drawImage(i, ox + tx * ts, oy + ty * ts, ts + 0.5, ts + 0.5); }
  const ecran = (lat, lon) => { let px = ox + wx(lon) * s; const py = oy + wy(lat) * s; const larg = s;
    while (px < -larg / 2 + w / 2 - larg / 2) px += larg; while (px > w / 2 + larg / 2) px -= larg; return [px, py]; };
  const trace = (l, couleur, ep, tiret) => { x.strokeStyle = couleur; x.lineWidth = ep; x.setLineDash(tiret || []); x.beginPath(); let pr = null;
    l.forEach(q => { const p = ecran(q[0], q[1]); if (pr && Math.abs(p[0] - pr[0]) < s / 2) x.lineTo(p[0], p[1]); else x.moveTo(p[0], p[1]); pr = p; }); x.stroke(); x.setLineDash([]); };
  const sol = P.sol || [];
  // The whole predicted pass, dashed, under the part followed (a pass followed only in part no longer looks cut short).
  if (P.solp && P.solp.length > 1) trace(P.solp.map(q => [q[1], q[2]]), 'rgba(0,150,170,.55)', 2, [6, 5]);
  trace(sol.map(q => [q[1], q[2]]), 'rgba(0,229,255,.35)', 3);
  const fait = sol.filter(q => q[0] <= t).map(q => [q[1], q[2]]); const ici = solA(t); if (ici) fait.push([ici[1], ici[2]]);
  trace(fait, '#00E5FF', 4);
  P.marques.filter(m => m.k === 'SSTV').forEach(m => { const l = sol.filter(q => q[0] >= m.de && q[0] <= m.a).map(q => [q[1], q[2]]);
    const a = solA(m.de), b = solA(m.a); if (a) l.unshift([a[1], a[2]]); if (b) l.push([b[1], b[2]]); trace(l, COULHEX.SSTV, 7); });
  if (ici) {
    // The footprint as one polygon: longitudes continuous, closed over the pole when it holds it, a turn each side too.
    const rho = Math.acos(6371 / (6371 + ici[3])) * 180 / Math.PI;
    const u = []; let ref = null;
    empreinte(ici[1], ici[2], rho).forEach(q => { let l = q[1]; if (ref != null) { while (l - ref > 180) l -= 360; while (l - ref < -180) l += 360; } ref = l; u.push([q[0], l]); });
    const tour = u.slice(), polaire = u.length > 1 && Math.abs(u[u.length - 1][1] - u[0][1]) > 180;
    if (polaire) { const pole = ici[1] >= 0 ? 85.05 : -85.05; u.push([pole, u[u.length - 1][1]], [pole, u[0][1]]); }
    const px = lon => ox + wx(lon) * s, py = lat => oy + wy(lat) * s;
    for (const d of [-360, 0, 360]) {
      x.beginPath(); u.forEach((q, k) => k ? x.lineTo(px(q[1] + d), py(q[0])) : x.moveTo(px(q[1] + d), py(q[0]))); x.closePath();
      x.fillStyle = 'rgba(255,194,26,.12)'; x.fill();
      // Its edge only: the way round over the pole is not one.
      x.beginPath(); tour.forEach((q, k) => k ? x.lineTo(px(q[1] + d), py(q[0])) : x.moveTo(px(q[1] + d), py(q[0]))); if (!polaire) x.closePath();
      x.strokeStyle = 'rgba(255,194,26,.9)'; x.lineWidth = 2; x.stroke();
    }
  }
  // The stations worked or heard, as the video draws them: a dot on the track at their moment, named;
  // where they are, small and grey, named, linked to it.
  P.marques.filter(m => m.k !== 'SSTV' && m.de <= t).forEach(m => {
    // On the part followed when the moment is in it, else on the predicted pass.
    const dansSol = sol.length > 1 && m.de >= sol[0][0] && m.de <= sol[sol.length - 1][0];
    const sat = dansSol ? solA(m.de) : (P.solp && P.solp.length > 1 ? interpole(P.solp, m.de, 1, 2, false) : solA(m.de));
    const q = sat ? ecran(sat[1], sat[2]) : null;
    if (m.lat != null) {
      const p = ecran(m.lat, m.lon);
      if (q) { x.strokeStyle = 'rgba(122,130,142,.75)'; x.lineWidth = 1.2; x.beginPath(); x.moveTo(p[0], p[1]); x.lineTo(q[0], q[1]); x.stroke(); }
      x.fillStyle = '#fff'; x.beginPath(); x.arc(p[0], p[1], 5, 0, 7); x.fill(); x.fillStyle = '#7A828E'; x.beginPath(); x.arc(p[0], p[1], 3.5, 0, 7); x.fill();
      etiquette(x, m.t, p[0] + 7, p[1] + 10);
    }
    if (q) {
      x.fillStyle = '#fff'; x.beginPath(); x.arc(q[0], q[1], 6, 0, 7); x.fill(); x.fillStyle = COULHEX[couleur(m)]; x.beginPath(); x.arc(q[0], q[1], 4.5, 0, 7); x.fill();
      etiquette(x, m.t, q[0] + 8, q[1] - (m.k === 'SIGNET' ? -22 : 10));
    }
  });
  // The FT4/FT8 stations heard: a dot where their locator is, named, fading when they are heard no more; a thin line to the satellite for the first seconds.
  if (O.ftCarte && P.ftc && P.ftc.length) {
    const places = []; x.font = 'bold 11px system-ui';
    P.ftc.forEach(q => {
      if (t < q[0] || t > q[1]) return;
      const al = Math.min(1, (q[1] - t) / 10000), p = ecran(q[2], q[3]), cl = FTC_COUL[q[6]] || FTC_COUL.x;
      const tx = O.ftCarteMode === 'locator' ? q[5] : O.ftCarteMode === 'les-deux' ? q[4] + ' · ' + q[5] : q[4];
      x.globalAlpha = al;
      if (t - q[0] < 8000) { const sat = solA(q[0]); if (sat) { const s2 = ecran(sat[1], sat[2]); x.globalAlpha = al * .6; x.strokeStyle = cl; x.lineWidth = 1; x.beginPath(); x.moveTo(p[0], p[1]); x.lineTo(s2[0], s2[1]); x.stroke(); x.globalAlpha = al; } }
      x.fillStyle = '#fff'; x.beginPath(); x.arc(p[0], p[1], 4.5, 0, 7); x.fill(); x.fillStyle = cl; x.beginPath(); x.arc(p[0], p[1], 3.2, 0, 7); x.fill();
      const w = x.measureText(tx).width + 8; let py = p[1] + 4;
      for (let i = 0; i < 5 && places.some(b => Math.abs(b[1] - py) < 14 && p[0] + 6 < b[0] + b[2] && b[0] < p[0] + 6 + w); i++) py += 14;
      places.push([p[0] + 6, py, w]);
      x.fillStyle = 'rgba(255,255,255,.85)'; x.fillRect(p[0] + 5, py - 10, w, 14); x.fillStyle = '#111'; x.fillText(tx, p[0] + 9, py);
      x.globalAlpha = 1;
    });
  }
  // The links between the FT4/FT8 stations through the satellite: the sender up (orange), the one called down (cyan); a ring where a CQ was just called.
  if (O.ftLiens && P.lia) {
    const sat = ici ? ecran(ici[1], ici[2]) : null;
    const fleche = (p1, p2, cl) => {
      x.strokeStyle = cl; x.fillStyle = cl; x.lineWidth = 2; x.beginPath(); x.moveTo(p1[0], p1[1]); x.lineTo(p2[0], p2[1]); x.stroke();
      const a = Math.atan2(p2[1] - p1[1], p2[0] - p1[0]); x.beginPath(); x.moveTo(p2[0], p2[1]);
      x.lineTo(p2[0] - 9 * Math.cos(a - .45), p2[1] - 9 * Math.sin(a - .45)); x.lineTo(p2[0] - 9 * Math.cos(a + .45), p2[1] - 9 * Math.sin(a + .45)); x.closePath(); x.fill();
    };
    if (sat) P.lia.l.forEach(k => {
      if (t < k[0] || t > k[1]) return;
      x.globalAlpha = Math.min(1, (k[1] - t) / 4000);
      if (k[4] != null) fleche(ecran(k[4], k[5]), sat, LIA_MONTEE);
      if (k[6] != null) fleche(sat, ecran(k[6], k[7]), LIA_DESCENTE);
      x.globalAlpha = 1;
    });
    x.font = 'bold 11px system-ui'; const lx = 10, ly = h - 14, w1 = x.measureText(T.lia_montee).width, w2 = x.measureText(T.lia_descente).width;
    x.fillStyle = 'rgba(255,255,255,.9)'; x.fillRect(lx - 4, ly - 12, w1 + w2 + 74, 18);
    x.strokeStyle = LIA_MONTEE; x.lineWidth = 3; x.beginPath(); x.moveTo(lx, ly - 3); x.lineTo(lx + 18, ly - 3); x.stroke(); x.fillStyle = '#111'; x.fillText(T.lia_montee, lx + 23, ly);
    const lx2 = lx + 38 + w1; x.strokeStyle = LIA_DESCENTE; x.beginPath(); x.moveTo(lx2, ly - 3); x.lineTo(lx2 + 18, ly - 3); x.stroke(); x.fillText(T.lia_descente, lx2 + 23, ly);
  }
  if (P.qth) { const p = ecran(P.qth[0], P.qth[1]); x.fillStyle = '#111'; x.beginPath(); x.arc(p[0], p[1], 7, 0, 7); x.fill(); x.strokeStyle = '#fff'; x.lineWidth = 2; x.stroke();
    if (O.locator) etiquette(x, [P.indicatif, P.loc].filter(v => v).join(' · '), p[0] - 12, p[1] + 4, true); }
  satEcranX = ici ? ecran(ici[1], ici[2])[0] : null;
  if (ici) { const p = ecran(ici[1], ici[2]); x.fillStyle = '#FFC21A'; x.beginPath(); x.arc(p[0], p[1], 9, 0, 7); x.fill(); x.strokeStyle = '#0B1016'; x.lineWidth = 2; x.stroke(); }
}
function etiquette(x, texte, px, py, gauche) {
  if (!texte) return; x.font = 'bold 12px system-ui'; const w = x.measureText(texte).width + 10;
  const ax = gauche ? px - w : px; x.fillStyle = 'rgba(255,255,255,.9)'; x.fillRect(ax, py - 9, w, 18);
  x.fillStyle = '#111'; x.fillText(texte, ax + 5, py + 4);
}

// ------------------------------------------------------------ the moment
function avant(l, tt) { let r = null; for (const x of l) { if (x[0] <= tt) r = x; else break; } return r; }
function libelleS(v) { return v <= 120 ? 'S' + Math.round(v * 9 / 120) : 'S9+' + Math.min(60, Math.max(10, Math.round((v - 120) * 60 / 121 / 10) * 10)); }
function part(n) { return Math.max(0, Math.min(1, n <= 120 ? n / 120 * 0.6 : 0.6 + (n - 120) / 121 * 0.4)); }
let imageVue = '';
function majMoment() {
  const n = S.ps.length;
  g('heure').textContent = (n > 1 ? jour(t).replace(/ \d\d:\d\dZ?$/, '') + ' ' : '') + hms(t) + (utc ? ' UTC' : '');
  // The pass's times; several: which one, the pictures received so far.
  const haut = (P.pts || []).reduce((m, x) => x[2] > m[2] ? x : m, [P.de, 0, -90]);
  g('sInfo').textContent = (n > 1 ? tf('s_passage', S.i + 1, n) + ' · ' + tf('s_recues', S.images.filter(m => m.a <= t).length) + ' — ' : '') +
    'AOS ' + hms(P.de) + ' · TCA ' + hms(haut[0]).slice(0, 5) + ' (' + Math.round(haut[2]) + '°) · LOS ' + hms(P.a);
  // In the margins, before the AOS or after the LOS: how long to go or since, not the pass's end's pointing.
  const q = t >= P.de && t <= P.a ? ptA(t) : null;
  g('angles').textContent = q ? 'Az ' + Math.round(q[1]) + '°  ·  El ' + Math.round(q[2]) + '°' : t < P.de ? tf('s_aos_dans', mmss(P.de - t)) : T.s_apres_los + ' + ' + mmss(t - P.a);
  const f = O.freq ? avant(P.freq, t + 2000) : null; g('rx').textContent = f ? 'RX ' + (f[1] / 1e6).toFixed(4) + ' MHz' : '';
  const avecS = O.smetre && P.sig.length;
  ['smetre', 'grad', 'lectureS'].forEach(id => g(id).classList.toggle('cache', !avecS));
  if (avecS) {
    const s = avant(P.sig, t); const v = s && t - s[0] <= 3000 ? s[1] : null;
    const pic = P.sig.filter(x => x[0] <= t && x[0] >= t - 2000).reduce((m, x) => Math.max(m, x[1]), -1);
    const lu = v == null ? -1 : part(v), pp = pic < 0 ? -1 : part(pic);
    g('lectureS').textContent = v == null ? '' : T.smetre + ' ' + libelleS(v);
    [...g('smetre').children].forEach((b, i) => { const fr = (i + 0.5) / 46; b.classList.toggle('on', fr <= lu); b.classList.toggle('pic', pp > lu && Math.abs(fr - pp) < 0.5 / 46); });
  }
  const img = O.sstv ? P.marques.find(m => m.k === 'SSTV' && m.f && t >= m.de && t <= m.a + 4000) : null;
  const im = g('imageMoment');
  if (img) { if (imageVue !== img.f + '#' + tourVersion) { im.src = url('/image', { f: img.f, id: P.id, n: tourVersion }); imageVue = img.f + '#' + tourVersion; } im.style.display = 'block';
    const fr = Math.max(0, Math.min(1, (t - img.de) / Math.max(1, img.a - img.de))); im.style.clipPath = 'inset(0 0 ' + ((1 - fr) * 100).toFixed(1) + '% 0)'; }
  else { im.style.display = 'none'; imageVue = ''; }
  const st = O.fiches ? P.marques.filter(m => (m.k === 'QSO' || m.k === 'APRS') && t >= m.de - 2000 && t <= m.a + 12000).pop() : null;
  const cm = g('carteMoment'); cm.innerHTML = '';
  if (st) { const fi = fiches[st.t] || fiches[(st.t || '').split('-')[0]];
    cm.appendChild(el('div', {}, [el('span', { class: 'pastille', style: 'background:' + COUL[couleur(st)] }), el('b', { text: st.t })]));
    if (fi) cm.appendChild(el('div', { class: 'nom', text: [fi.nom, fi.qth, fi.pays, fi.loc].filter(v => v).join(' · ') }));
    if (st.d) cm.appendChild(el('div', { class: 'nom', text: st.d })); }
  majGenesis();
  majEncart();
  majCasc();
  majLogo();
  majTextes();
  majSt();
  majMarq();
}

// ------------------------------------------------------------ the contacts box
let encartCle = '';
/** The box where the replay has it: a fraction of the free room of the screen. */
function placeEncart(b) {
  const e = g('ecran'); if (!e) return;
  const lx = Math.max(0, e.clientWidth - b.offsetWidth), ly = Math.max(0, e.clientHeight - b.offsetHeight);
  b.style.left = Math.round(Math.max(0, Math.min(1, O.encartX)) * lx) + 'px'; b.style.top = Math.round(Math.max(0, Math.min(1, O.encartY)) * ly) + 'px';
}
/**
 * The contacts of the pass the time has reached (the whole list, or only the last one), the newest lit up with a twinkling star for six
 * seconds of the replay. Only the box's contents change when a contact comes or the star goes out.
 */
function majEncart() {
  const b = g('encartContacts'); if (!b) return;
  if (!O.encart || !P) { b.classList.remove('on'); return; }
  b.classList.add('on');
  const tous = P.marques.filter(m => m.k === 'QSO').sort((x, y) => x.de - y.de), atteints = tous.filter(m => m.de <= t);
  const dernier = atteints[atteints.length - 1], brille = !!dernier && t - dernier.de < 6000;
  const liste = O.encartCumul ? atteints : atteints.slice(-1);
  const cle = (O.encartCumul ? '1' : '0') + '|' + P.id + '|' + liste.map(m => m.de + m.t).join(',') + '|' + (brille ? 'b' : '');
  if (cle !== encartCle) {
    encartCle = cle;
    const l = g('ecListe'); l.innerHTML = '';
    if (!liste.length) l.appendChild(el('div', { class: 'ec-v', text: T.encart_vide }));
    liste.slice(-14).forEach(m => l.appendChild(el('div', { class: 'ec-ligne' + (brille && m === dernier ? ' neuf' : '') }, [el('span', { class: 'h', text: hms(m.de).slice(0, 8) }), el('b', { text: m.t }), el('span', { class: 'm', text: m.d || '' })])));
    g('ecEtoile').style.visibility = brille ? 'visible' : 'hidden';
  }
  placeEncart(b);
}
(function () {
  let prise = null;
  document.addEventListener('pointerdown', ev => {
    const b = ev.target.closest && ev.target.closest('#encartContacts'); if (!b || ev.target.closest('button')) return;
    const e = g('ecran').getBoundingClientRect(), r = b.getBoundingClientRect();
    prise = { dx: ev.clientX - r.left, dy: ev.clientY - r.top, e: e, b: b }; b.setPointerCapture(ev.pointerId); ev.preventDefault();
  });
  document.addEventListener('pointermove', ev => {
    if (!prise) return;
    const e = g('ecran').getBoundingClientRect(), b = prise.b, lx = Math.max(1, e.width - b.offsetWidth), ly = Math.max(1, e.height - b.offsetHeight);
    O.encartX = Math.max(0, Math.min(1, (ev.clientX - e.left - prise.dx) / lx)); O.encartY = Math.max(0, Math.min(1, (ev.clientY - e.top - prise.dy) / ly)); placeEncart(b);
  });
  const fin = () => { if (prise) { prise = null; garde(); } };
  document.addEventListener('pointerup', fin); document.addEventListener('pointercancel', fin);
})();

// ------------------------------------------------------------ the waterfall over the replay
// The recording's FT4/FT8 waterfall (the live tab's analysis, read from the WAV by SatMe-PC), its 46 last seconds at the replay's time, the
// newest at the top as on the reception tab, the callsigns of the pass's decodes written at their frequency in their slot.
const CASC = {}, CASC_PAL = (() => {
  const arr = [[5, 7, 13], [20, 40, 110], [30, 160, 170], [240, 200, 60], [255, 255, 230]], out = [];
  for (let i = 0; i < 256; i++) { const v = i / 255 * 4, k = Math.min(3, Math.floor(v)), f = v - k; out.push(arr[k].map((c, n) => Math.round(c + (arr[k + 1][n] - c) * f))); }
  return out;
})();
let cascT = -1, cascTaille = '';
function cascIndicatif(x) {
  const m = String(x || '').replace(/[<>]/g, '').trim().split(/\s+/).filter(Boolean);
  const appel = w => /^[A-Z0-9]{1,3}[0-9][A-Z0-9]{0,3}[A-Z](\/[A-Z0-9]+)?$/i.test(w) && w.length >= 3;
  if (!m.length) return '';
  if (m[0] === 'CQ' || m[0] === 'QRZ') return m.slice(1).find(appel) || '';
  return appel(m[1] || '') ? m[1] : '';
}
function cascPlace(b) {
  const e = g('ecran'); if (!e) return;
  const l = Math.max(.18, Math.min(1, O.cascL)) * e.clientWidth, h = Math.max(.12, Math.min(1, O.cascH)) * e.clientHeight;
  b.style.width = Math.round(l) + 'px'; b.style.height = Math.round(h) + 'px';
  b.style.left = Math.round(Math.max(0, Math.min(1, O.cascX)) * Math.max(0, e.clientWidth - l)) + 'px'; b.style.top = Math.round(Math.max(0, Math.min(1, O.cascY)) * Math.max(0, e.clientHeight - h)) + 'px';
}
function cascCharge(s) {
  const cle = P.id + '#' + s.n;
  if (CASC[cle]) return CASC[cle];
  const c = CASC[cle] = { etat: 'charge' };
  lire('/cascade', { id: P.id, n: s.n }).then(j => {
    if (!j || !j.ok) { c.etat = 'non'; return; }
    const bin = atob(j.donnees), d = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) d[i] = bin.charCodeAt(i);
    Object.assign(c, { etat: 'ok', d: d, cols: j.colonnes, lignes: j.lignes, pas: j.pasMs, basse: j.basse, haute: j.haute }); cascT = -1; majCasc();
  }).catch(() => { c.etat = 'non'; });
  return c;
}
function majCasc() {
  const b = g('cadreCasc'); if (!b) return;
  const i = P && O.cascFt && window.SATME_PC ? morceauA(t) : -1;
  if (i < 0 || !P.sons[i]) { b.classList.remove('on'); return; }
  b.classList.add('on'); cascPlace(b);
  const s = P.sons[i], c = cascCharge(s), cv = g('ccToile'), tit = g('ccTitre');
  const taille = cv.clientWidth + 'x' + cv.clientHeight;
  if (c.etat !== 'ok') { tit.textContent = T.casc_titre + ' · ' + (c.etat === 'non' ? T.casc_aucune : T.casc_attente); return; }
  if (Math.abs(t - cascT) < 100 && taille === cascTaille) return;
  cascT = t; cascTaille = taille;
  const dpr = window.devicePixelRatio || 1, w = cv.clientWidth, h = cv.clientHeight;
  if (cv.width !== Math.round(w * dpr) || cv.height !== Math.round(h * dpr)) { cv.width = Math.round(w * dpr); cv.height = Math.round(h * dpr); }
  const x = cv.getContext('2d'); x.setTransform(dpr, 0, 0, dpr, 0, 0); x.fillStyle = '#05070D'; x.fillRect(0, 0, w, h);
  const vue = 46000, k1 = Math.floor((t - s.o) / c.pas), k0 = Math.max(0, Math.ceil((t - vue - s.o) / c.pas)), n = Math.min(c.lignes - 1, k1) - k0 + 1;
  if (n > 0) {
    const img = x.createImageData(c.cols, n);
    for (let r = 0; r < n; r++) { const k = Math.min(c.lignes - 1, k1) - r;
      for (let q = 0; q < c.cols; q++) { const p = CASC_PAL[c.d[k * c.cols + q]], o = 4 * (r * c.cols + q); img.data[o] = p[0]; img.data[o + 1] = p[1]; img.data[o + 2] = p[2]; img.data[o + 3] = 255; } }
    const tmp = document.createElement('canvas'); tmp.width = c.cols; tmp.height = n; tmp.getContext('2d').putImageData(img, 0, 0);
    x.imageSmoothingEnabled = false; x.drawImage(tmp, 0, 0, w, n * c.pas / vue * h);
  }
  const Y = tt => (t - tt) / vue * h, X = hz => (hz - c.basse) / (c.haute - c.basse) * w, ft = P.ft || [];
  // The slots' edges and their times.
  const fts = ft.length ? ftDuree(ft[0].m) : 7500;
  x.font = '10px system-ui'; x.textAlign = 'left';
  for (let tt = Math.floor(t / fts) * fts; tt > t - vue; tt -= fts) { const y = Y(tt); x.strokeStyle = 'rgba(232,240,247,.3)'; x.setLineDash([4, 4]); x.beginPath(); x.moveTo(0, y); x.lineTo(w, y); x.stroke(); x.setLineDash([]);
    x.fillStyle = Math.floor(tt / fts) % 2 === 0 ? '#3FE0C8' : '#FFB454'; x.fillText(ftHeure(tt), w - 52, y - 2); }
  // The callsigns, in the slot they sent in, at their audio frequency.
  x.font = 'bold 11px system-ui'; const places = [];
  ft.forEach(d => {
    const tl = d.t + ftDuree(d.m) * 0.85; if (tl > t || tl < t - vue) return;
    // The sender the station's decoder gave (compound calls such as SM/R1CR included), else read from the text.
    const ind = d.de || cascIndicatif(d.x); if (!ind) return;
    const px = X(d.hz), lw = x.measureText(ind).width + 6; let y = Y(tl);
    while (places.some(q => Math.abs(q[1] - y) < 14 && px < q[0] + q[2] && q[0] < px + lw)) y += 14;
    places.push([px, y, lw]); if (y < 10 || y > h) return;
    x.fillStyle = 'rgba(5,7,13,.75)'; x.fillRect(px - 2, y - 11, lw, 14);
    x.fillStyle = d.mi ? '#FF6B6B' : d.q ? '#FF5FA2' : d.c ? '#5BD68A' : '#E8F0F7'; x.fillText(ind, px + 1, y);
  });
  tit.textContent = T.casc_titre + ' · ' + ftHeure(t);
}
(function () {
  let prise = null;
  document.addEventListener('pointerdown', ev => {
    const b = ev.target.closest && ev.target.closest('#cadreCasc'); if (!b) return;
    const e = g('ecran').getBoundingClientRect(), r = b.getBoundingClientRect();
    prise = { x: ev.clientX, y: ev.clientY, dx: ev.clientX - r.left, dy: ev.clientY - r.top, e: e, b: b, taille: ev.target.classList.contains('poignee'), l: r.width, h: r.height };
    b.setPointerCapture(ev.pointerId); ev.preventDefault();
  });
  document.addEventListener('pointermove', ev => {
    if (!prise) return;
    const e = prise.e, b = prise.b;
    if (prise.taille) { O.cascL = Math.max(.18, Math.min(1, (prise.l + ev.clientX - prise.x) / e.width)); O.cascH = Math.max(.12, Math.min(1, (prise.h + ev.clientY - prise.y) / e.height)); }
    else { const lx = Math.max(1, e.width - b.offsetWidth), ly = Math.max(1, e.height - b.offsetHeight);
      O.cascX = Math.max(0, Math.min(1, (ev.clientX - e.left - prise.dx) / lx)); O.cascY = Math.max(0, Math.min(1, (ev.clientY - e.top - prise.dy) / ly)); }
    cascPlace(b); cascT = -1; majCasc();
  });
  const fin = () => { if (prise && prise.b.id === 'cadreCasc') { prise = null; garde(); } };
  document.addEventListener('pointerup', fin); document.addEventListener('pointercancel', fin);
})();

// ------------------------------------------------------------ film templates, the fade, the music (SatMe-PC)
let musNom = null;
async function musCharge() { try { const j = await lire('/musique/etat'); musNom = j.ok ? (j.nom || '♪') : null; } catch (e) {} }
/** The film's looks in one gesture: what it opens and ends on, the fade, the silences skipped, the sound, the subtitles' look. */
// Where speech is in the pass(es) (the subtitles' lines, the voice messages, else the voice zones): the music plays in full outside.
let paroleL = [], paroleCle = '';
function paroleCharge(force) {
  if (!window.SATME_PC || !S || !O.mus || !O.musParole) return; const k = S.ids.join(',');
  if (!force && paroleCle === k) return; paroleCle = k;
  lire('/parole', { ids: k }).then(j => { if (paroleCle === k) { paroleL = j.parole || []; dessineFrise(); } }).catch(() => {});
}
function paroleDessine(x, w, h) {
  if (!window.SATME_PC || !O.mus || !O.musParole || !S) return; paroleCharge(false);
  let d = P.de; x.fillStyle = 'rgba(176,140,255,.85)';
  const barre = (a, b) => { if (b > a) x.fillRect(tx(a, w), h - 22, Math.max(2, tx(b, w) - tx(a, w)), 3); };
  paroleL.forEach(r => { barre(d, r[0]); d = Math.max(d, r[1]); }); barre(d, P.a);
}
let gardesL = [], gardesCle = '';
function gardesCharge() {
  if (!window.SATME_PC || !S || !O.att) return; const k = S.ids.join(','); gardesCle = k;
  lire('/gardes', { ids: k }).then(j => { if (gardesCle === k) gardesL = j.gardes || []; }).catch(() => {});
}
/** The preview's sound volume: the radio's noise lowered (a little each time, no click) where there is no voice nor data. */
function volumeBruit(a, tt) {
  let cible = 1;
  const zs = window.SATME_PC && S ? silLit().filter(z => z[2] === 's' || z[2] === 'g') : [], dz = zs.find(z => tt >= z[0] && tt <= z[1]);
  if (dz) cible = dz[2] === 'g' ? 1 : 1 - Math.max(0, Math.min(1, O.attN / 100));
  else if (window.SATME_PC && O.att && S) { if (gardesCle !== S.ids.join(',')) gardesCharge(); if (!gardesL.some(r => tt >= r[0] && tt <= r[1])) cible = 1 - Math.max(0, Math.min(1, O.attN / 100)); }
  a.volume = Math.max(0, Math.min(1, a.volume + (cible - a.volume) * 0.25));
}
function blocFilm(p) {
  p.appendChild(titreBloc(T.mf_titre));
  const mod = {
    promo: { intro: 'kepler', introStyle: 'entree', introS: 3, musStyle: 'cinematique', ouverture: true, recap: true, vignettes: true, sstv: true, fiches: true, locator: true, avecSon: true, accelere: true, fondu: true, res: 'HD', sonAccelere: true, surActivite: true },
    simple: { ouverture: false, recap: false, vignettes: false, accelere: true, fondu: false, avecSon: true },
    complet: { musStyle: 'documentaire', ouverture: true, recap: true, vignettes: true, sstv: true, fiches: true, locator: true, avecSon: true, accelere: false, fondu: true } };
  const applique = async k => {
    Object.assign(O, mod[k]);
    if (k === 'promo') { O.mus = musNom !== null; O.musDuck = true; try { if (!stModeles) stModeles = await lire('/soustitres/modeles'); O.stz = JSON.parse(JSON.stringify(stModeles.promo)); } catch (e) {} if (stListe.length) O.st = true; }
    garde(); panneau(); rafraichit();
  };
  p.appendChild(el('div', { class: 'commandes' }, [['promo', T.mf_promo], ['simple', T.mf_simple], ['complet', T.mf_complet]]
    .map(x => el('button', { type: 'button', class: 'bouton', text: x[1], onclick: () => applique(x[0]) }))));
  p.appendChild(caseOpt('fondu', T.mf_fondu, null));
  // The animated opening with a mascot: which, which style, how long, a short closing too, and a preview that plays its frames.
  p.appendChild(titreBloc(T.in_titre));
  const sel1 = (cle, opts) => { const x = el('select', { onchange: ev => { O[cle] = cle === 'introS' ? +ev.target.value : ev.target.value; garde(); } }, opts.map(o => el('option', { value: o[0], text: o[1] }))); x.value = O[cle]; return x; };
  p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.in_titre }), sel1('intro', [['', T.in_aucune], ['gamma', T.in_gamma], ['kepler', T.in_kepler], ['doppler', T.in_doppler], ['trio', T.in_trio]])]));
  p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.in_entree.split(':')[0] }), sel1('introStyle', [['entree', T.in_entree], ['satellite', T.in_satellite], ['radio', T.in_radio], ['trio', T.in_style_trio]])]));
  // What the bubble says: the mascot's own words, the film's title, or a text of one's own.
  const txt = el('input', { type: 'text', maxlength: 200, placeholder: T.in_texte, value: O.introTexte, style: 'width:100%' });
  txt.oninput = () => { O.introTexte = txt.value; garde(); };
  p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.in_bulle }), sel1('introBulle', [['dialogue', T.in_bulle_dialogue], ['titre', T.in_bulle_titre], ['libre', T.in_bulle_libre]])]));
  p.appendChild(el('label', { class: 'rangee' }, [txt]));
  p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: '⏱' }), sel1('introS', [[3, T.in_court], [6, T.in_moyen], [10, T.in_long]])]));
  p.appendChild(caseOpt('outro', T.in_outro, null));
  const im = el('img', { alt: '', style: 'width:100%;max-width:420px;border-radius:8px;display:none;margin-top:6px' }); let tim = null;
  const bap = el('button', { type: 'button', class: 'bouton', text: T.in_apercu, onclick: () => {
    if (tim) { clearInterval(tim); tim = null; bap.textContent = T.in_apercu; return; }
    if (!O.intro || !P) return;
    const n = O.introS * 8, no = O.outro ? 24 : 0; let k = 0; im.style.display = 'block'; bap.textContent = T.in_arret;
    tim = setInterval(() => { const fin = k >= n; if (k >= n + no) { clearInterval(tim); tim = null; bap.textContent = T.in_apercu; return; }
      im.src = url('/intro/image', { id: P.id, ids: S.ids.join(','), intro: O.intro, introStyle: O.introStyle, introS: O.introS, introBulle: O.introBulle, introTexte: O.introTexte, titre: S.titre || '', k: fin ? k - n : k, fin: fin ? '1' : '0' }); k++; }, 125); } });
  p.appendChild(el('div', { class: 'commandes' }, [bap])); p.appendChild(im);
  p.appendChild(el('div', { class: 'aide', text: T.in_aide }));
  // The radio's noise lowered where there is neither voice nor data (the preview's volume too).
  p.appendChild(caseOpt('att', T.att_case, () => { gardesCharge(); }));
  const va = el('b'), ra = el('input', { type: 'range', min: 0, max: 100, step: 5, value: O.attN });
  const ma = () => { va.textContent = O.attN + ' %'; }; ra.oninput = () => { O.attN = +ra.value; garde(); ma(); }; ma();
  p.appendChild(el('label', { class: 's-curseur' }, [el('span', { text: T.att_niveau }), ra, va]));
  p.appendChild(el('div', { class: 'aide', text: T.att_aide }));
  p.appendChild(el('div', { class: 'aide', text: T.mf_aide }));
  // The music: the user's own file, lowered under a voice.
  p.appendChild(titreBloc(T.mus_titre));
  p.appendChild(caseOpt('mus', T.mus_case, null));
  const sel = el('input', { type: 'file', accept: 'audio/*', class: 'cache' }), msg = el('div', { class: 'aide', text: musNom !== null ? '♪ ' + musNom : T.mus_aucune });
  sel.onchange = async () => {
    const f = sel.files && sel.files[0]; if (!f) return;
    msg.textContent = '…';
    let j; try { j = await envoie('/musique/envoie', { nom: f.name }, f); } catch (x) { return; }
    if (j.ok) { O.mus = true; garde(); await musCharge(); panneau(); } else msg.textContent = j.erreur || T.n_echec;
  };
  p.appendChild(el('div', { class: 'commandes' }, [el('button', { type: 'button', class: 'bouton', text: T.mus_choisir, onclick: () => sel.click() }), sel,
    musNom !== null ? el('button', { type: 'button', class: 'bouton discret', text: T.mus_retirer, onclick: async () => { await envoie('/musique/efface', {}); O.mus = false; garde(); musNom = null; panneau(); } }) : el('span')]));
  p.appendChild(msg);
  const v = el('b'), r = el('input', { type: 'range', min: 5, max: 100, step: 1, value: O.musN });
  const montre = () => { v.textContent = O.musN + ' %'; }; r.oninput = () => { O.musN = +r.value; garde(); montre(); }; montre();
  p.appendChild(el('label', { class: 's-curseur' }, [el('span', { text: T.mus_niveau }), r, v]));
  p.appendChild(caseOpt('musDuck', T.mus_duck, null));
  p.appendChild(caseOpt('musParole', T.mus_parole, () => { paroleCharge(true); dessineFrise(); }));
  p.appendChild(el('div', { class: 'aide', text: T.mus_aide }));
  blocMusiqueIa(p);
}
// The music made here by the optional engine: styles, length, a library of pieces to hear, keep, delete and choose for this film.
let musIa = null, musIaMinuteur = null;
async function musIaCharge() { try { musIa = await lire('/musique/ia'); } catch (e) {} }
function musFilmCle() { return S ? S.ids.join(',') : ''; }
function musFilmId() {
  if (!window.SATME_PC || !musIa) return '';
  let id = ''; try { id = JSON.parse(localStorage.getItem('satme-journal-musfilm') || '{}')[musFilmCle()] || ''; } catch (e) {}
  return musIa.bibliotheque.some(m => m.id === id) ? id : '';
}
function musFilmSet(id) { try { const m = JSON.parse(localStorage.getItem('satme-journal-musfilm') || '{}'); if (id) m[musFilmCle()] = id; else delete m[musFilmCle()]; localStorage.setItem('satme-journal-musfilm', JSON.stringify(m)); } catch (e) {} chronoAJour(); }
function blocMusiqueIa(p) {
  const d = musIa;
  if (!d || !d.dispo) {
    p.appendChild(el('div', { class: 'aide', text: T.musia_absent }));
    // The engine installed from here in one click (SatMe-PC), its state found by itself.
    if (d && window.SATME_PC) { const b = el('div'); p.appendChild(b); miaBloc(b, 'musique', base + '/', () => musIaCharge().then(() => { if (onglet === 'options' && S) panneau(); })); }
    if (!d) musIaCharge().then(() => { if (onglet === 'options' && S) panneau(); });
    return;
  }
  p.appendChild(titreBloc(T.musia_titre));
  const st = el('select', { onchange: ev => { O.musStyle = ev.target.value; garde(); } }, d.styles.map(x => el('option', { value: x, text: T['musia_st_' + x] })));
  st.value = d.styles.includes(O.musStyle) ? O.musStyle : d.styles[0];
  const du = el('select', { onchange: ev => { O.musDuree = +ev.target.value; garde(); } }, d.durees.map(x => el('option', { value: x, text: x + ' s' })));
  du.value = d.durees.includes(+O.musDuree) ? O.musDuree : d.durees[0];
  const nom = el('input', { type: 'text', placeholder: T.musia_nom, maxlength: 40 });
  p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.musia_style }), st]));
  p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.musia_duree }), du]));
  p.appendChild(el('label', { class: 'rangee' }, [nom]));
  const etat = el('div', { class: 'aide' }), barre = el('progress', { max: 100, value: 0, class: 'cache' });
  const gen = el('button', { type: 'button', class: 'bouton', text: T.musia_generer }), ann = el('button', { type: 'button', class: 'bouton discret cache', text: T.musia_annuler });
  const suit = async () => {
    await musIaCharge(); const w = musIa && musIa.travail;
    if (w && w.etat === 'cours') { gen.disabled = true; ann.classList.remove('cache'); barre.classList.remove('cache'); barre.value = Math.round(w.progres * 100); etat.textContent = tf('musia_cours', Math.round(w.progres * 100)); musIaMinuteur = setTimeout(suit, 2000); return; }
    gen.disabled = false; ann.classList.add('cache'); barre.classList.add('cache');
    if (w && w.etat === 'fini') { etat.textContent = T.musia_fini; if (onglet === 'options' && S) panneau(); }
    else if (w && w.etat === 'annule') etat.textContent = T.musia_annule;
    else if (w && w.etat === 'echec') etat.textContent = T.musia_echec + ' : ' + (w.message || '');
  };
  gen.onclick = async () => {
    const j = await lire('/musique/ia/genere', { style: st.value, duree: du.value, nom: nom.value });
    if (!j.ok) { etat.textContent = j.raison === 'deja' ? T.musia_occupe : (T.musia_echec + ' : ' + (j.message || j.raison)); return; }
    suit();
  };
  ann.onclick = async () => { await lire('/musique/ia/annule'); };
  p.appendChild(el('div', { class: 'commandes' }, [gen, ann])); p.appendChild(barre); p.appendChild(etat);
  if (d.travail && d.travail.etat === 'cours') suit();
  // The library, and this film's choice.
  p.appendChild(titreBloc(T.musia_biblio));
  if (!d.bibliotheque.length) p.appendChild(el('div', { class: 'aide', text: T.musia_vide }));
  const choisi = musFilmId();
  const sel = el('select', { onchange: ev => { musFilmSet(ev.target.value); majSt(); } }, [el('option', { value: '', text: T.musia_film_main })].concat(d.bibliotheque.map(m => el('option', { value: m.id, text: m.nom + ' · ' + m.duree + ' s' }))));
  sel.value = choisi;
  p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.musia_film }), sel]));
  d.bibliotheque.forEach(m => {
    const au = el('audio', { controls: '', preload: 'none', src: url('/musique/ia/morceau', { id: m.id }), style: 'width:100%' });
    p.appendChild(el('div', { class: 'stz-zone' }, [el('div', { class: 'aide', text: m.nom + ' · ' + (T['musia_st_' + m.style] || m.style) + ' · ' + m.duree + ' s · ' + new Date(m.date).toLocaleDateString() }), au,
      el('div', { class: 'commandes' }, [
        el('button', { type: 'button', class: 'bouton', text: T.musia_utiliser, onclick: () => { O.mus = true; garde(); musFilmSet(m.id); panneau(); } }),
        el('button', { type: 'button', class: 'bouton discret', text: T.musia_supprimer, onclick: async () => { if (!(await msgDemande(T.musia_supprimer_q))) return; await lire('/musique/ia/supprime', { id: m.id }); await musIaCharge(); panneau(); } })])]));
  });
  p.appendChild(caseOpt('musCredit', T.musia_credit_case, null));
  p.appendChild(el('div', { class: 'aide', text: T.musia_aide }));
}

// ------------------------------------------------------------ the subtitles of the recordings (SatMe-PC)
// Written down once by SatMe-PC's local engine (offline), kept per pass; here: read for the preview (the same rules as the film's), asked to be written.
// Two zones (the words heard, their translation), each with its own place and look; a manual shift per film.
const ST_DEF = { orig: { on: true, x: .5, y: .9, l: .86, police: '', taille: .04, gras: true, it: false, couleur: '#FFFFFF', contour: 1.5, ombre: true, fond: .45, align: 'center', fondu: true },
  trad: { on: true, x: .5, y: .99, l: .86, police: '', taille: .036, gras: false, it: true, couleur: '#FFD166', contour: 1.5, ombre: true, fond: .45, align: 'center', fondu: true } };
const ST_POLICES = [['', 'police_defaut'], ['serif', 'Serif'], ['mono', 'Mono'], ['orbitron', 'Orbitron'], ['audiowide', 'Audiowide'], ['exo2', 'Exo 2'], ['russo', 'Russo One'], ['michroma', 'Michroma'], ['bungee', 'Bungee'], ['monoton', 'Monoton']];
let stListe = [], stCle = '', stEtat = null, stModeles = null, stPolicesCss = false;
/** The zones' settings, copied from the defaults before the first change (so that what is kept is only what was changed). */
function stz() { if (O.stz === OD.stz) O.stz = JSON.parse(JSON.stringify(OD.stz)); return O.stz; }
function stDecCle() { return S ? S.ids.join(',') : ''; }
function stDecGet() { try { return +(JSON.parse(localStorage.getItem('satme-journal-stdec') || '{}')[stDecCle()] || 0); } catch (e) { return 0; } }
function stDecSet(v) { try { const m = JSON.parse(localStorage.getItem('satme-journal-stdec') || '{}'); if (v) m[stDecCle()] = v; else delete m[stDecCle()]; localStorage.setItem('satme-journal-stdec', JSON.stringify(m)); } catch (e) {} chronoAJour(); }
function stCharge() {
  if (!window.SATME_PC || !S) return;
  const k = S.ids.join(','); stCle = k;
  lire('/soustitres/liste', { ids: k, epel: O.stEpel ? '1' : '0' }).then(j => { if (stCle === k) { stListe = j.repliques || []; majSt(); dessineStLignes(); } }).catch(() => {});
}
function stPolices() {
  if (stPolicesCss) return; stPolicesCss = true;
  const e = document.createElement('style');
  e.textContent = ST_POLICES.filter(x => x[0] && x[0] !== 'serif' && x[0] !== 'mono').map(x => "@font-face{font-family:'sp-" + x[0] + "';src:url('" + url('/police', { f: x[0] }) + "') format('truetype');font-display:swap}").join('\n');
  document.head.appendChild(e);
}
function stFamille(id) { return id === 'serif' ? 'serif' : id === 'mono' ? 'monospace' : id ? "'sp-" + id + "',sans-serif" : 'inherit'; }
/** The line at the preview's time (shifted by the film's setting): the same hold as the film's (300 ms after its end). */
function stCue(tt) { const d = stDecGet(); let r = null; for (const c of stListe) { if (tt >= c.de + d && tt <= c.a + d + 300) r = c; } return r; }
function stOpacite(z, tt, c) {
  const dim = (c.c !== undefined && c.c < 0.5) ? 0.6 : 1;
  if (!z.fondu) return dim; const d = stDecGet();
  return dim * Math.max(.02, Math.min(Math.min(1, (tt - c.de - d) / 250), Math.min(1, (c.a + d + 300 - tt) / 300)));
}
/** The text in [e]; the callsigns and squares ([marques]: [start, end] pairs) in a warm colour. */
function stTexte(e, texte, marques) {
  if (!marques || !marques.length) { e.textContent = texte; return; }
  e.textContent = ''; let pos = 0;
  for (const m of marques) { if (m[0] < pos) continue; if (m[0] > pos) e.appendChild(document.createTextNode(texte.slice(pos, m[0]))); const sp = document.createElement('span'); sp.style.color = '#ffd740'; sp.textContent = texte.slice(m[0], m[1]); e.appendChild(sp); pos = m[1]; }
  if (pos < texte.length) e.appendChild(document.createTextNode(texte.slice(pos)));
}
/** One zone's box on the preview: its text, its look, its place (shares of the free room). */
function stBoite(e, z, texte, W, H, opa, marques) {
  stTexte(e, texte, O.stEpel ? marques : null); const fs = Math.max(6, z.taille * H), k = H / 720, c = z.contour * k, st = e.style;
  st.fontSize = fs + 'px'; st.fontFamily = stFamille(z.police); st.fontWeight = z.gras ? '700' : '400'; st.fontStyle = z.it ? 'italic' : 'normal';
  st.color = z.couleur; st.textAlign = z.align; st.width = Math.round(z.l * W) + 'px'; st.padding = (fs * .35) + 'px'; st.borderRadius = (fs * .35) + 'px';
  st.background = 'rgba(0,0,0,' + z.fond + ')'; st.opacity = opa;
  const o = []; if (c > 0) for (let i = 0; i < 12; i++) { const a = 2 * Math.PI * i / 12; o.push((Math.cos(a) * c).toFixed(1) + 'px ' + (Math.sin(a) * c).toFixed(1) + 'px 0 #000'); }
  if (z.ombre) o.push((2 * k + c / 2).toFixed(1) + 'px ' + (2 * k + c / 2).toFixed(1) + 'px 3px rgba(0,0,0,.6)');
  st.textShadow = o.join(',');
  e.classList.add('on');
  st.left = Math.round(Math.max(0, Math.min(1, z.x)) * Math.max(0, W - e.offsetWidth)) + 'px';
  st.top = Math.round(Math.max(0, Math.min(1, z.y)) * Math.max(0, H - e.offsetHeight)) + 'px';
}
/** How many lines already said show dimmed above the current one (0: none). */
function stNbPasse() { return O.stPasseOn ? Math.max(0, Math.min(3, +O.stPasse || 0)) : 0; }
/** The [n] lines said just before [c] (oldest first), those ended more than 15 s before it left out: as the film draws them. */
function stPassees(c, n) {
  if (!c || n <= 0) return [];
  const i = stListe.indexOf(c), out = [];
  for (let j = i - 1; j >= 0 && out.length < n; j--) { const p = stListe[j]; if (p.de >= c.de) continue; if (c.de - p.a > 15000) break; out.unshift(p); }
  return out;
}
/** The lines already said in [e] above the box [m] (the same size and wrapping as the film's, dimmed); the oldest dropped when they would leave the preview or cover [autre]. */
function stBoitePassee(e, z, textes, W, H, opa, m, autre) {
  e.innerHTML = '';
  textes = textes.map(x => (x || '').trim()).filter(x => x);
  if (!textes.length || !m.classList.contains('on')) { e.classList.remove('on'); return; }
  const fs = Math.max(6, z.taille * H), k = H / 720, c = z.contour * k, st = e.style;
  const o = []; if (c > 0) for (let i = 0; i < 12; i++) { const an = 2 * Math.PI * i / 12; o.push((Math.cos(an) * c).toFixed(1) + 'px ' + (Math.sin(an) * c).toFixed(1) + 'px 0 #000'); }
  if (z.ombre) o.push((2 * k + c / 2).toFixed(1) + 'px ' + (2 * k + c / 2).toFixed(1) + 'px 3px rgba(0,0,0,.6)');
  for (const tx of textes) e.appendChild(el('div', { text: tx, style: 'padding:' + (fs * .35) + 'px;border-radius:' + (fs * .35) + 'px;margin-bottom:' + (2 * k) + 'px;background:rgba(0,0,0,' + z.fond + ')' }));
  st.fontSize = fs + 'px'; st.fontFamily = stFamille(z.police); st.fontWeight = z.gras ? '700' : '400'; st.fontStyle = z.it ? 'italic' : 'normal';
  st.color = z.couleur; st.textAlign = z.align; st.width = m.style.width; st.opacity = opa * 0.55; st.textShadow = o.join(',');
  e.classList.add('on'); st.left = m.style.left;
  const ao = autre && autre.classList.contains('on') ? { l: autre.offsetLeft, t: autre.offsetTop, r: autre.offsetLeft + autre.offsetWidth, b: autre.offsetTop + autre.offsetHeight } : null;
  while (e.firstChild) {
    const top = m.offsetTop - e.offsetHeight - 2, bas = m.offsetTop - 2, gx = m.offsetLeft, dx = gx + m.offsetWidth;
    const couvre = ao && gx < ao.r && ao.l < dx && top < ao.b && ao.t < bas;
    if (top >= 0 && !couvre) { st.top = top + 'px'; return; }
    e.removeChild(e.firstChild);
  }
  e.classList.remove('on');
}
function majSt() {
  const a = g('stOrig'), b = g('stTrad'), e = g('ecran'), ap = g('stOrigP'), bp = g('stTradP'); if (!a || !b || !e) return;
  const off = () => { a.classList.remove('on'); b.classList.remove('on'); if (ap) ap.classList.remove('on'); if (bp) bp.classList.remove('on'); };
  if (!(window.SATME_PC && O.st && S && !S.trans)) { off(); return; }
  stPolices();
  if (stCle !== S.ids.join(',')) stCharge();
  const c = stCue(t), Z = O.stz, W = e.clientWidth, H = e.clientHeight, regle = onglet === 'options';
  // Setting the look with the options open: an example shows where there is no line, to be moved and tried.
  const ox = c ? (c.t || '').trim() : regle ? T.st_exemple_orig : '', tx = c ? (c.x || '').trim() : regle ? T.st_exemple_trad : '';
  if (Z.orig.on && ox) stBoite(a, Z.orig, ox, W, H, c ? stOpacite(Z.orig, t, c) : 1, c && c.t.trim() === ox ? c.mt : null); else a.classList.remove('on');
  if (Z.trad.on && tx) stBoite(b, Z.trad, tx, W, H, c ? stOpacite(Z.trad, t, c) : 1, c && c.x.trim() === tx ? c.mx : null); else b.classList.remove('on');
  // The lines just said, dimmed above (the example shows one while the options are open).
  const av = c ? stPassees(c, stNbPasse()) : [], sortie = c && Z.orig.fondu ? Math.max(.02, Math.min(1, (c.a + stDecGet() + 300 - t) / 300)) : 1;
  const exP = !c && regle && stNbPasse() > 0;
  if (ap) stBoitePassee(ap, Z.orig, exP ? [T.st_exemple_passe] : av.map(x => x.t), W, H, sortie, a, b);
  if (bp) stBoitePassee(bp, Z.trad, exP ? [] : av.map(x => x.x), W, H, c && Z.trad.fondu ? sortie : 1, b, a);
}
(function () {
  let prise = null;
  document.addEventListener('pointerdown', ev => {
    const b = ev.target.closest && ev.target.closest('.stz'); if (!b) return;
    const r = b.getBoundingClientRect();
    prise = { dx: ev.clientX - r.left, dy: ev.clientY - r.top, e: g('ecran').getBoundingClientRect(), b: b, cle: b.id === 'stOrig' ? 'orig' : 'trad' };
    b.setPointerCapture(ev.pointerId); ev.preventDefault();
  });
  document.addEventListener('pointermove', ev => {
    if (!prise) return;
    const e = prise.e, b = prise.b, z = stz()[prise.cle], lx = Math.max(1, e.width - b.offsetWidth), ly = Math.max(1, e.height - b.offsetHeight);
    z.x = Math.max(0, Math.min(1, (ev.clientX - e.left - prise.dx) / lx)); z.y = Math.max(0, Math.min(1, (ev.clientY - e.top - prise.dy) / ly));
    majSt();
  });
  const fin = () => { if (prise) { prise = null; garde(); } };
  document.addEventListener('pointerup', fin); document.addEventListener('pointercancel', fin);
})();
/** The settings of one zone: its case, its font, size, style, colour, outline, band, alignment, width, fade. */
function stReglagesZone(cle, titre) {
  const z = () => stz()[cle], ch = () => { garde(); majSt(); };
  const d = el('details', { class: 'stz-zone' }, [el('summary', { text: titre })]);
  const on = el('input', { type: 'checkbox' }); on.checked = O.stz[cle].on; on.onchange = () => { z().on = on.checked; ch(); };
  d.appendChild(el('label', { class: 'rangee' }, [on, el('span', { text: T.st_afficher })]));
  const pol = el('select', { onchange: ev => { z().police = ev.target.value; ch(); } }, ST_POLICES.map(x => el('option', { value: x[0], text: x[1] === 'police_defaut' ? T.st_police_defaut : x[1] })));
  pol.value = O.stz[cle].police; d.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.st_police }), pol]));
  const cur = (k, lib, min, max, pas, fmt) => { const v = el('b'), r = el('input', { type: 'range', min: min, max: max, step: pas, value: O.stz[cle][k] });
    const m = () => { v.textContent = fmt(+O.stz[cle][k]); }; r.oninput = () => { z()[k] = +r.value; m(); ch(); }; m();
    return el('label', { class: 's-curseur' }, [el('span', { text: lib }), r, v]); };
  d.appendChild(cur('taille', T.st_taille, .015, .12, .001, x => (x * 100).toFixed(1) + ' %'));
  d.appendChild(cur('l', T.st_largeur, .2, 1, .01, x => Math.round(x * 100) + ' %'));
  const cb = (k, lib) => { const c = el('input', { type: 'checkbox' }); c.checked = !!O.stz[cle][k]; c.onchange = () => { z()[k] = c.checked; ch(); }; return el('label', { class: 'rangee' }, [c, el('span', { text: lib })]); };
  d.appendChild(el('div', { class: 'colonnes' }, [cb('gras', T.st_gras), cb('it', T.st_italique), cb('ombre', T.st_ombre), cb('fondu', T.st_fondu)]));
  const col = el('input', { type: 'color', value: O.stz[cle].couleur }); col.oninput = () => { z().couleur = col.value; ch(); };
  d.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.st_couleur }), col]));
  d.appendChild(cur('contour', T.st_contour, 0, 6, .5, x => x + ' px'));
  d.appendChild(cur('fond', T.st_fond, 0, 1, .05, x => Math.round(x * 100) + ' %'));
  const al = el('select', { onchange: ev => { z().align = ev.target.value; ch(); } }, [['left', T.st_gauche], ['center', T.st_centre], ['right', T.st_droite]].map(x => el('option', { value: x[0], text: x[1] })));
  al.value = O.stz[cle].align; d.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.st_align }), al]));
  return d;
}
/** The panel's block: the case, the two zones' looks, the presets, the shift, and « write them down » for the passes of the session. */
function blocSt(p) {
  p.appendChild(titreBloc(T.st_titre));
  p.appendChild(caseOpt('st', T.st_case, () => { stCharge(); majSt(); }));
  p.appendChild(caseOpt('stTrad', T.st_traduire, null));
  // How much text: the engine's thresholds (voice detector, no-speech, confidence) from strict to « keep what is faint ».
  const vs = el('b'), rs = el('input', { type: 'range', min: 0, max: 100, step: 5, value: O.stSens });
  const ms = () => { vs.textContent = O.stSens + ' %'; }; rs.oninput = () => { O.stSens = +rs.value; garde(); ms(); }; ms();
  p.appendChild(el('label', { class: 's-curseur' }, [el('span', { text: T.st_sens }), rs, vs]));
  p.appendChild(el('div', { class: 'aide', text: T.st_sens_aide }));
  // The lines already said, dimmed above the current one: to read them again (the film the same).
  p.appendChild(caseOpt('stPasseOn', T.st_passe, () => majSt()));
  const vp = el('b'), rp = el('input', { type: 'range', min: 1, max: 3, step: 1, value: O.stPasse });
  const mp = () => { vp.textContent = tf('st_passe_n', O.stPasse); }; rp.oninput = () => { O.stPasse = +rp.value; garde(); mp(); majSt(); }; mp();
  p.appendChild(el('label', { class: 's-curseur' }, [el('span', { text: T.st_passe_nb }), rp, vp]));
  p.appendChild(caseOpt('stEpel', T.st_epel, () => { stCharge(); majSt(); }));
  // The sound cleaned before it is written down, and the language of the pass (auto: French or English; « all »: QO-100's many languages).
  p.appendChild(caseOpt('stNet', T.st_net, null));
  p.appendChild(el('div', { class: 'aide', text: T.st_net_aide }));
  const lg = el('select', { onchange: ev => { O.stLangue = ev.target.value; garde(); } }, [['auto', T.st_langue_auto], ['fr', 'Français'], ['en', 'English'], ['de', 'Deutsch'], ['it', 'Italiano'], ['es', 'Español'], ['nl', 'Nederlands'], ['tout', T.st_langue_tout]].map(x => el('option', { value: x[0], text: x[1] })));
  lg.value = O.stLangue; p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.st_langue }), lg]));
  const zones = el('div'), refait = () => { zones.innerHTML = ''; zones.appendChild(stReglagesZone('orig', T.st_orig)); zones.appendChild(stReglagesZone('trad', T.st_trad)); garde(); majSt(); };
  // The looks kept: the three of SatMe-PC, and the ones saved here.
  const lu = () => { try { return JSON.parse(localStorage.getItem('satme-journal-st-modeles') || '{}'); } catch (e) { return {}; } };
  const sel = el('select'), remplit = () => {
    sel.innerHTML = ''; sel.appendChild(el('option', { value: '', text: T.st_modeles }));
    [['classique', T.st_classique], ['discret', T.st_discret], ['promo', T.st_promo]].forEach(x => sel.appendChild(el('option', { value: 'p:' + x[0], text: x[1] })));
    Object.keys(lu()).forEach(n => sel.appendChild(el('option', { value: 'u:' + n, text: '★ ' + n })));
  };
  remplit();
  sel.onchange = async () => {
    const v = sel.value; if (!v) return;
    let m = null;
    if (v.startsWith('p:')) { if (!stModeles) stModeles = await lire('/soustitres/modeles'); m = stModeles[v.slice(2)]; } else m = lu()[v.slice(2)];
    if (m) { O.stz = JSON.parse(JSON.stringify(m)); refait(); }
    sel.value = '';
  };
  const gardeModele = el('button', { type: 'button', class: 'bouton', text: T.st_enregistrer, onclick: async () => {
    const n = ((await msgSaisie(T.st_nom, '')) || '').trim().slice(0, 30); if (!n) return;
    const m = lu(); m[n] = JSON.parse(JSON.stringify(O.stz)); try { localStorage.setItem('satme-journal-st-modeles', JSON.stringify(m)); } catch (e) {} remplit(); } });
  const sup = el('button', { type: 'button', class: 'bouton discret', text: T.st_supprimer, onclick: () => {
    const v = sel.value; if (!v.startsWith('u:')) return; const m = lu(); delete m[v.slice(2)]; try { localStorage.setItem('satme-journal-st-modeles', JSON.stringify(m)); } catch (e) {} remplit(); } });
  p.appendChild(el('div', { class: 'commandes' }, [sel, gardeModele, sup]));
  p.appendChild(zones); zones.appendChild(stReglagesZone('orig', T.st_orig)); zones.appendChild(stReglagesZone('trad', T.st_trad));
  p.appendChild(el('div', { class: 'aide', text: T.st_deplace }));
  // The film's shift: seconds, kept for this film; « align on this phrase »: the replay paused where a phrase begins, the nearest line is brought to it.
  const v = el('b'), r = el('input', { type: 'range', min: -5, max: 5, step: .05, value: stDecGet() / 1000 });
  const montre = () => { v.textContent = (stDecGet() / 1000 >= 0 ? '+' : '') + (stDecGet() / 1000).toFixed(2) + ' s'; };
  r.oninput = () => { stDecSet(Math.round(+r.value * 1000)); montre(); majSt(); }; montre();
  p.appendChild(el('label', { class: 's-curseur' }, [el('span', { text: T.st_decalage }), r, v]));
  p.appendChild(el('div', { class: 'commandes' }, [
    el('button', { type: 'button', class: 'bouton', text: T.st_caler, title: T.st_caler_aide, onclick: () => {
      if (!stListe.length) return;
      let c = stListe[0]; for (const x of stListe) if (Math.abs(t - x.de) < Math.abs(t - c.de)) c = x;
      stDecSet(Math.max(-10000, Math.min(10000, Math.round(t - c.de)))); r.value = stDecGet() / 1000; montre(); majSt(); } }),
    el('button', { type: 'button', class: 'bouton discret', text: '↺', onclick: () => { stDecSet(0); r.value = 0; montre(); majSt(); } })]));
  p.appendChild(el('div', { class: 'aide', text: T.st_caler_aide }));
  const etat = el('div', { class: 'aide' }), barre = el('progress', { max: 100, value: 0, class: 'cache' });
  const bouton = el('button', { type: 'button', class: 'bouton', text: T.st_ecrire });
  const lit = async () => {
    let j; try { j = await lire('/soustitres/etat', { ids: S.ids.join(',') }); } catch (x) { return; }
    stEtat = j;
    const prets = j.passages.filter(q => q.pret), nb = prets.reduce((a, q) => a + q.nb, 0), sans = j.passages.filter(q => !q.enregistre).length;
    etat.textContent = (!j.moteur ? T.st_pas_moteur + ' ' : '') + (prets.length ? tf('st_prets', nb, prets.length, j.passages.length) : T.st_rien) + (sans ? ' · ' + T.st_pas_son + ' ×' + sans : '');
    dessineStLignes();
  };
  bouton.onclick = async () => {
    bouton.disabled = true; barre.classList.remove('cache');
    try {
      const j = await lire('/soustitres/prepare', { ids: S.ids.join(','), trad: O.stTrad ? '1' : '0', epel: O.stEpel ? '1' : '0', sens: O.stSens, net: O.stNet ? '1' : '0', langue: O.stLangue });
      if (!j.ok) { etat.textContent = j.raison === 'moteur' ? T.st_pas_moteur : j.raison === 'occupe' ? T.st_occupe : T.st_echec; return; }
      while (true) {
        await new Promise(r => setTimeout(r, 1000));
        const e = await lire('/travail', { n: j.travail });
        barre.value = Math.round(e.progres * 100); etat.textContent = tf('st_cours', Math.round(e.progres * 100));
        if (e.fini) { if (!e.ok) etat.textContent = T.st_echec + (e.resultat && e.resultat.erreur ? ' : ' + e.resultat.erreur : ''); break; }
      }
    } catch (x) {} finally { bouton.disabled = false; barre.classList.add('cache'); await lit(); stCharge(); }
  };
  p.appendChild(el('div', { class: 'commandes' }, [bouton])); p.appendChild(barre); p.appendChild(etat);
  p.appendChild(el('div', { class: 'aide', text: T.st_aide }));
  p.appendChild(el('div', { id: 'stLignes' }));
  lit(); majSt(); dessineStLignes(); stCharge();
}
// The written lines of the pass (what was heard, in its language), each with its English translation under it, or the button to make it.
let stTradAttente = 0, stTradErr = '';
function dessineStLignes() {
  const b = g('stLignes'); if (!b) return;
  b.innerHTML = '';
  if (!stListe.length) return;
  b.appendChild(el('div', { class: 'aide', style: 'margin-top:8px', text: T.st_lignes + ' (' + stListe.length + ')' }));
  const cadre = el('div', { style: 'max-height:220px;overflow:auto;border:1px solid rgba(255,255,255,.15);border-radius:8px;padding:4px 8px' });
  stListe.forEach(c => {
    const k = [el('div', { class: 'rangee' }, [el('span', { class: 'h', text: hms(c.de) }), el('span', { style: 'font-style:italic', text: c.t })])];
    if (c.x) k.push(el('div', { class: 'aide', style: 'margin-left:4px', text: c.x }));
    else if (stEtat && stEtat.moteur !== false) k.push(stTradAttente ? el('span', { class: 'aide', text: T.voix_trad_en_cours })
      : el('button', { class: 'discret', text: T.voix_trad, title: T.voix_trad_aide, onclick: () => traduisSt(c.de) }));
    cadre.appendChild(el('div', { style: 'margin:3px 0' }, k));
  });
  b.appendChild(cadre);
  if (stListe.some(c => !c.x) && stEtat && stEtat.moteur !== false && !stTradAttente)
    b.appendChild(el('button', { class: 'discret', style: 'margin-top:4px', text: T.voix_trad_tout, title: T.voix_trad_aide, onclick: () => traduisSt('') }));
  if (stEtat && stEtat.moteur === false) b.appendChild(el('div', { class: 'aide', style: 'color:var(--rose)', text: T.voix_trad_moteur }));
  if (stTradErr) b.appendChild(el('div', { class: 'aide', style: 'color:var(--rose)', text: T['voix_trad_' + stTradErr] || stTradErr }));
}
async function traduisSt(de) {
  stTradErr = '';
  let j; try { j = await envoie('/soustitres/traduis', { ids: S.ids.join(','), de: de === '' ? '' : String(de) }); } catch (x) { return; }
  if (!j.ok) { stTradErr = j.raison === 'vide' ? 'echec' : (j.raison || 'echec'); dessineStLignes(); return; }
  stTradAttente = Date.now(); dessineStLignes();
  while (stTradAttente && Date.now() - stTradAttente < 600000) {
    await new Promise(r => setTimeout(r, 2500));
    let e; try { e = await lire('/soustitres/etat', { ids: S.ids.join(',') }); } catch (x) { continue; }
    if (!e.trad) { stTradErr = e.tradErr || ''; break; }
  }
  stTradAttente = 0;
  try { stEtat = await lire('/soustitres/etat', { ids: S.ids.join(',') }); } catch (x) {}
  stCharge(); dessineStLignes();
}

// ------------------------------------------------------------ the picture or logo laid over the films (SatMe-PC)
// Kept by SatMe-PC (« /logo »); here: shown where the films will have it, moved with the mouse, its width and opacity from the options.
let logoPret = false, logoV = 0;
let logoUrl = '';
function logoRecharge() {
  const u = url('/logo', { v: ++logoV }), pr = new Image();
  pr.onload = () => { logoUrl = u; logoPret = true; const im = g('logoApercu'); if (im) im.src = u; majLogo(); if (onglet === 'options' && S) panneau(); };
  pr.onerror = () => { logoPret = false; majLogo(); if (onglet === 'options' && S) panneau(); };
  pr.src = u;
}
function majLogo() {
  const im = g('logoApercu'), e = g('ecran'); if (!im || !e) return;
  if (logoPret && im.getAttribute('src') !== logoUrl) im.src = logoUrl;
  const on = !!(window.SATME_PC && O.logo && logoPret && P && im.naturalWidth > 0);
  im.classList.toggle('on', on); if (!on) return;
  const W = e.clientWidth, H = e.clientHeight;
  let l = Math.max(.03, Math.min(.6, O.logoL)) * W, h = l * im.naturalHeight / im.naturalWidth;
  if (h > H) { h = H; l = h * im.naturalWidth / im.naturalHeight; }
  im.classList.toggle('sc', !!O.logoSC);
  im.style.width = Math.round(l) + 'px'; im.style.height = Math.round(h) + 'px'; im.style.opacity = Math.max(0, Math.min(1, O.logoO));
  im.style.left = Math.round(Math.max(0, Math.min(1, O.logoX)) * Math.max(0, W - l)) + 'px'; im.style.top = Math.round(Math.max(0, Math.min(1, O.logoY)) * Math.max(0, H - h)) + 'px';
}
(function () {
  let prise = null;
  document.addEventListener('pointerdown', ev => {
    const b = ev.target.closest && ev.target.closest('#logoApercu'); if (!b) return;
    const e = g('ecran').getBoundingClientRect(), r = b.getBoundingClientRect();
    prise = { dx: ev.clientX - r.left, dy: ev.clientY - r.top, e: e, b: b };
    b.setPointerCapture(ev.pointerId); ev.preventDefault();
  });
  document.addEventListener('pointermove', ev => {
    if (!prise) return;
    const e = prise.e, b = prise.b, lx = Math.max(1, e.width - b.offsetWidth), ly = Math.max(1, e.height - b.offsetHeight);
    O.logoX = Math.max(0, Math.min(1, (ev.clientX - e.left - prise.dx) / lx)); O.logoY = Math.max(0, Math.min(1, (ev.clientY - e.top - prise.dy) / ly));
    majLogo();
  });
  const fin = () => { if (prise) { prise = null; garde(); } };
  document.addEventListener('pointerup', fin); document.addEventListener('pointercancel', fin);
})();
// ------------------------------------------------------------ free texts over the film (SatMe-PC): placed by dragging, kept with the options
const TXT_COULEURS = { 'FFFFFF': 'txt_blanc', 'FFD166': 'txt_jaune', '3FE0C8': 'txt_cyan' };
let txtSel = -1;
function textesUtiles() { return (O.textes || []).filter(t => t && String(t.t || '').trim() !== ''); }
function txtMaj(i, ch) { O.textes = O.textes.map((t, k) => k === i ? Object.assign({}, t, ch) : t); garde(); majTextes(); }
function majTextes() {
  const c = g('txtCouche'), e = g('ecran'); if (!c || !e) return;
  const l = window.SATME_PC && P ? (O.textes || []) : [], W = e.clientWidth, H = e.clientHeight;
  while (c.children.length > l.length) c.removeChild(c.lastChild);
  while (c.children.length < l.length) c.appendChild(el('div', { class: 'txtFilm' }));
  l.forEach((t, i) => {
    const d = c.children[i], vide = String(t.t || '').trim() === '';
    d.dataset.i = i; d.textContent = vide ? '…' : t.t;
    d.className = 'txtFilm on' + (t.f ? ' band' : '') + (i === txtSel ? ' sel' : '');
    d.style.fontSize = Math.max(6, t.s * H) + 'px'; d.style.color = '#' + t.c;
    const bw = d.offsetWidth, bh = d.offsetHeight;
    d.style.left = Math.round(Math.max(0, Math.min(W - bw, t.x * W - bw / 2))) + 'px';
    d.style.top = Math.round(Math.max(0, Math.min(H - bh, t.y * H - bh / 2))) + 'px';
  });
}
(function () {
  let prise = null;
  document.addEventListener('pointerdown', ev => {
    const b = ev.target.closest && ev.target.closest('.txtFilm'); if (!b) return;
    const e = g('ecran').getBoundingClientRect(), r = b.getBoundingClientRect();
    prise = { dx: ev.clientX - (r.left + r.width / 2), dy: ev.clientY - (r.top + r.height / 2), e: e, i: +b.dataset.i };
    b.setPointerCapture(ev.pointerId); ev.preventDefault();
  });
  document.addEventListener('pointermove', ev => {
    if (!prise) return;
    const e = prise.e, k = (v, a) => Math.max(0, Math.min(1, v / Math.max(1, a)));
    O.textes = O.textes.map((t, j) => j === prise.i ? Object.assign({}, t, { x: k(ev.clientX - e.left - prise.dx, e.width), y: k(ev.clientY - e.top - prise.dy, e.height) }) : t);
    majTextes();
  });
  const fin = () => { if (prise) { prise = null; garde(); } };
  document.addEventListener('pointerup', fin); document.addEventListener('pointercancel', fin);
})();
function blocTextes(p) {
  p.appendChild(titreBloc(T.txt_titre));
  p.appendChild(el('div', { class: 'commandes' }, [el('button', { type: 'button', class: 'bouton', text: T.txt_ajouter, onclick: () => {
    O.textes = (O.textes || []).concat([{ t: T.txt_defaut, x: .5, y: .85, s: .05, c: 'FFFFFF', f: true }]); txtSel = O.textes.length - 1; garde(); majTextes(); panneau();
  } })]));
  (O.textes || []).forEach((t, i) => {
    const ta = el('textarea', { rows: '2', maxlength: '300', placeholder: T.txt_champ }); ta.value = t.t;
    ta.addEventListener('input', () => txtMaj(i, { t: ta.value }));
    const co = el('select', {}, Object.keys(TXT_COULEURS).map(k => el('option', { value: k, text: T[TXT_COULEURS[k]] }))); co.value = TXT_COULEURS[t.c] ? t.c : 'FFFFFF';
    co.addEventListener('change', () => txtMaj(i, { c: co.value }));
    const bd = el('input', { type: 'checkbox' }); bd.checked = !!t.f; bd.addEventListener('change', () => txtMaj(i, { f: bd.checked }));
    const r = el('input', { type: 'range', min: '.02', max: '.2', step: '.005', value: t.s }), v = el('b');
    const montre = () => { v.textContent = Math.round(t.s * 1000) / 10 + ' %'; };
    r.addEventListener('input', () => { t.s = +r.value; montre(); txtMaj(i, { s: +r.value }); }); montre();
    p.appendChild(el('div', { class: 'txt-ligne' }, [ta,
      el('div', { class: 'commandes' }, [el('span', { text: T.txt_couleur }), co, el('label', { class: 'rangee' }, [bd, el('span', { text: T.txt_bande })]),
        el('button', { type: 'button', class: 'bouton discret', text: T.txt_retirer, onclick: () => { O.textes = O.textes.filter((_, k) => k !== i); garde(); majTextes(); panneau(); } })]),
      el('label', { class: 's-curseur' }, [el('span', { text: T.txt_taille }), r, v])]));
  });
  p.appendChild(el('div', { class: 'aide', text: T.txt_aide }));
}
/** The panel's block: the case, the file chosen (sent to SatMe-PC), its width and opacity. */
function blocLogo(p) {
  p.appendChild(titreBloc(T.logo_titre));
  const sel = el('input', { type: 'file', accept: 'image/*', class: 'cache' }), msg = el('div', { class: 'aide' });
  sel.onchange = async () => {
    const f = sel.files && sel.files[0]; if (!f) return;
    msg.textContent = '…';
    let j; try { j = await envoie('/logo/envoie', {}, f); } catch (x) { return; }
    if (j.ok) { O.logo = true; O.logoRogner = false; O.logoFond = false; O.logoPip = ''; garde(); logoRecharge(); } else msg.textContent = j.erreur || T.n_echec;
  };
  p.appendChild(caseOpt('logo', T.logo_case, () => { majLogo(); }));
  p.appendChild(el('div', { class: 'commandes' }, [
    el('button', { type: 'button', class: 'bouton', text: T.logo_choisir, onclick: () => sel.click() }), sel,
    logoPret ? el('button', { type: 'button', class: 'bouton discret', text: T.logo_retirer, onclick: async () => { await envoie('/logo/efface', {}); O.logo = false; garde(); logoPret = false; majLogo(); panneau(); } }) : el('span', { class: 'aide', text: T.logo_aucun })]));
  const curs = (cle, lib, min, max, pas, fmt) => {
    const v = el('b'), r = el('input', { type: 'range', min: min, max: max, step: pas, value: O[cle] });
    const montre = () => { v.textContent = fmt(+O[cle]); };
    r.oninput = () => { O[cle] = +r.value; garde(); montre(); majLogo(); }; montre();
    return el('label', { class: 's-curseur' }, [el('span', { text: lib }), r, v]);
  };
  const traite = async () => {
    msg.textContent = '…';
    let j; try { j = await envoie('/logo/traite', { rogner: O.logoRogner ? 1 : 0, fond: O.logoFond ? 1 : 0, tol: O.logoTol, pip: O.logoPip || '' }); } catch (x) { return; }
    if (j.ok) { msg.textContent = ''; logoRecharge(); } else msg.textContent = j.erreur || T.n_echec;
  };
  if (logoPret) {
    p.appendChild(caseOpt('logoSC', T.logo_sans_contour, () => { majLogo(); }));
    p.appendChild(caseOpt('logoRogner', T.logo_rogner, traite));
    p.appendChild(caseOpt('logoFond', T.logo_fond, traite));
    const vt = el('b'), rt = el('input', { type: 'range', min: 0, max: 100, step: 1, value: O.logoTol });
    const mt = () => { vt.textContent = O.logoTol + ' %'; }; mt();
    rt.oninput = () => { O.logoTol = +rt.value; mt(); }; rt.onchange = () => { garde(); if (O.logoFond) traite(); };
    p.appendChild(el('label', { class: 's-curseur' }, [el('span', { text: T.logo_tol }), rt, vt]));
    // Preview on a transparency chequerboard; the eyedropper picks the colour to make transparent from the original.
    const ap = el('img', { id: 'logoDamier', alt: '', src: url('/logo', { v: logoV }), draggable: false, title: T.logo_pipette_aide });
    const pip = el('button', { type: 'button', class: 'bouton discret', text: T.logo_pipette, title: T.logo_pipette_aide });
    let enPipette = false;
    pip.onclick = () => { enPipette = !enPipette; pip.classList.toggle('actif', enPipette); ap.style.cursor = enPipette ? 'crosshair' : ''; };
    ap.onclick = (ev) => {
      if (!enPipette) return;
      const orig = new Image(); orig.crossOrigin = 'anonymous';
      orig.onload = () => {
        const c = document.createElement('canvas'); c.width = orig.naturalWidth; c.height = orig.naturalHeight;
        const x = c.getContext('2d'); x.drawImage(orig, 0, 0);
        const r = ap.getBoundingClientRect();
        const px = Math.max(0, Math.min(c.width - 1, Math.floor((ev.clientX - r.left) / r.width * c.width)));
        const py = Math.max(0, Math.min(c.height - 1, Math.floor((ev.clientY - r.top) / r.height * c.height)));
        const d = x.getImageData(px, py, 1, 1).data;
        O.logoPip = [d[0], d[1], d[2]].map(v => (v < 16 ? '0' : '') + v.toString(16)).join(''); O.logoFond = true; garde(); enPipette = false; traite(); panneau();
      };
      orig.src = url('/logo/orig', { v: ++logoV });
    };
    const rangee = [pip];
    if (O.logoPip) rangee.push(el('span', { class: 'aide', text: '#' + O.logoPip }));
    rangee.push(el('button', { type: 'button', class: 'bouton discret', text: T.logo_original, onclick: () => { O.logoRogner = false; O.logoFond = false; O.logoPip = ''; garde(); traite(); panneau(); } }));
    p.appendChild(el('div', { class: 'logo-damier' }, [ap]));
    p.appendChild(el('div', { class: 'commandes' }, rangee));
  }
  p.appendChild(curs('logoL', T.logo_taille, .03, .6, .01, x => Math.round(x * 100) + ' %'));
  p.appendChild(curs('logoO', T.logo_opacite, .05, 1, .05, x => Math.round(x * 100) + ' %'));
  p.appendChild(msg);
  p.appendChild(el('div', { class: 'aide', text: T.logo_aide }));
}

// ------------------------------------------------------------ the timeline
function tx(tt, w) { return (tt - vue0) / (vue1 - vue0) * w; }
function tDeX(x, w) { return vue0 + x / w * (vue1 - vue0); }
function dessineFrise() {
  const c = g('frise'); if (!c || !P) return;
  const w = c.clientWidth, h = c.clientHeight, dpr = window.devicePixelRatio || 1;
  if (c.width !== Math.round(w * dpr)) { c.width = Math.round(w * dpr); c.height = Math.round(h * dpr); }
  const x = c.getContext('2d'); x.setTransform(dpr, 0, 0, dpr, 0, 0); x.clearRect(0, 0, w, h);
  x.fillStyle = '#9AA7B4'; x.font = '10px system-ui'; x.textAlign = 'center';
  const pas = [10, 30, 60, 120, 300, 600].map(s => s * 1000).find(s => (vue1 - vue0) / s < w / 70) || 600000;
  for (let tt = Math.ceil(vue0 / pas) * pas; tt <= vue1; tt += pas) { const px = tx(tt, w); x.fillRect(px, h - 14, 1, 3); x.fillText(hms(tt).slice(0, pas < 60000 ? 8 : 5), px, h - 2); }
  x.fillStyle = '#18232D'; x.fillRect(tx(P.de, w), 4, tx(P.a, w) - tx(P.de, w), h - 20);
  P.sons.forEach(s => { x.fillStyle = 'rgba(63,224,200,.12)'; x.fillRect(tx(s.o + s.an, w), 4, tx(s.o + s.du, w) - tx(s.o + s.an, w), h - 20); });
  // The silences skipped: hatched (fast, silent); where the video runs in real time with the sound: a green line under it.
  if (O.accelere) segCorriges().forEach(s => { if (s[2] > 1) hachure(x, tx(s[0], w), 4, tx(s[1], w) - tx(s[0], w), h - 20); });
  if (C && O.avecSon) (C.pieces || []).forEach(q => {
    if (chReel(q[2])) { x.fillStyle = '#5BD68A'; x.fillRect(tx(q[0], w), h - 17, Math.max(2, tx(q[1], w) - tx(q[0], w)), 3); }
    // Sped-up sound (« Son accéléré »): lighter, where a recording is.
    else if (chSon(C, q[2])) P.sons.forEach(s => { const a = Math.max(q[0], s.o + s.an), b = Math.min(q[1], s.o + s.du);
      if (b > a) { x.fillStyle = '#A8EBC0'; x.fillRect(tx(a, w), h - 17, Math.max(2, tx(b, w) - tx(a, w)), 3); } });
  });
  const lg = g('friseLegende'); if (lg) lg.style.display = O.accelere || (C && O.avecSon) ? '' : 'none';
  const lgG = g('friseGenesis'); if (lgG) lgG.style.display = aDonnees() ? '' : 'none';
  x.fillStyle = 'rgba(205,215,230,.45)'; activite.forEach(r => x.fillRect(tx(r[0], w), 36, Math.max(2, tx(r[1], w) - tx(r[0], w)), 7));
  if (P.sig.length) { x.strokeStyle = 'rgba(235,240,245,.8)'; x.lineWidth = 1.3; x.beginPath();
    P.sig.forEach((s, i) => { const px = tx(s[0], w), py = h - 18 - part(s[1]) * 22; i ? x.lineTo(px, py) : x.moveTo(px, py); }); x.stroke(); }
  numDessine(x, w, h);
  friseGenesis(x, w, h);
  P.marques.forEach(m => { x.fillStyle = COULHEX[couleur(m)]; const a = tx(m.de, w), b = tx(m.a, w); x.fillRect(a, 8, Math.max(4, b - a), 24); });
  if (sel) { x.fillStyle = 'rgba(63,224,200,.18)'; x.fillRect(tx(sel[0], w), 0, tx(sel[1], w) - tx(sel[0], w), h - 16);
    x.fillStyle = '#3FE0C8'; x.fillRect(tx(sel[0], w), 0, 2, h - 16); x.fillRect(tx(sel[1], w) - 2, 0, 2, h - 16); }
  marqDessine(x, w, h);
  paroleDessine(x, w, h);
  silDessine(x, w, h);
  x.fillStyle = '#FFC21A'; x.fillRect(tx(t, w) - 1, 0, 3, h - 14);
}
/** A stretch hatched (the silences skipped): amber stripes over a dark veil, seen on the pass and in its margins. */
function hachure(x, x0, y0, l, h) {
  if (l <= 0) return;
  x.save(); x.beginPath(); x.rect(x0, y0, l, h); x.clip();
  x.fillStyle = 'rgba(10,15,24,.45)'; x.fillRect(x0, y0, l, h);
  x.strokeStyle = 'rgba(255,194,26,.55)'; x.lineWidth = 1.5; x.beginPath();
  for (let u = x0 - h; u < x0 + l; u += 7) { x.moveTo(u, y0 + h); x.lineTo(u + h, y0); }
  x.stroke(); x.restore();
}
function installeFrise() {
  const c = g('frise'); let pres = null;
  // What the mouse takes on the timeline, in this order: a marker (start / end of the pass), a zone drawn by hand (the zones mode on), else the stretch.
  c.addEventListener('pointerdown', ev => {
    if (ev.button !== 0) return;
    frMenuFerme();
    const w = c.clientWidth, mk = marqPris(ev.offsetX, w);
    if (mk) { c.setPointerCapture(ev.pointerId); marqPrise = mk; ev.preventDefault(); return; }
    if (silMode) { const zk = silPris(ev.offsetX, w); c.setPointerCapture(ev.pointerId); silPrise = zk; ev.preventDefault(); return; }
    c.setPointerCapture(ev.pointerId); pres = { x: ev.offsetX, y: ev.offsetY, t: tDeX(ev.offsetX, c.clientWidth), bouge: false, avant: sel }; });
  // A stretch only from a real drag (12 px); one under 10 s is dropped (the stretch before it kept), the press read as a click.
  c.addEventListener('pointermove', ev => {
    const w = c.clientWidth;
    if (silPrise) { silBouge(silPrise, Math.round(tDeX(ev.offsetX, w))); return; }
    if (marqPrise) { marqBouge(marqPrise, Math.round(tDeX(ev.offsetX, w))); return; }
    if (!pres) { c.style.cursor = marqPris(ev.offsetX, w) ? 'ew-resize' : silMode ? 'crosshair' : ''; return; }
    if (Math.abs(ev.offsetX - pres.x) > 12) pres.bouge = true;
    if (pres.bouge) { const b = tDeX(ev.offsetX, c.clientWidth); sel = [Math.min(pres.t, b), Math.max(pres.t, b)]; maj(); } });
  c.addEventListener('pointerup', () => {
    if (silPrise) { silPrise = null; silFin(); return; }
    if (marqPrise) { marqPrise = null; marqFin(); return; }
    if (pres && pres.bouge && sel && sel[1] - sel[0] < 10000) { sel = pres.avant; pres.bouge = false; }
    // In a digital zone: chosen (its violet strip opens it in Options instead of going there).
    if (pres && !pres.bouge) { if (!numClic(pres.t, pres.y)) cherche(pres.t); } else if (sel) deQuoi = 'sel';
    pres = null; maj(); if (onglet === 'fabriquer') panneau(); });
  c.addEventListener('pointercancel', () => { if (silPrise) { silPrise = null; silFin(); } if (marqPrise) { marqPrise = null; marqFin(); } pres = null; });
  // Right click: a little menu where the mouse is (a zone here, the zone under the mouse taken off, the start / end marker here).
  c.addEventListener('contextmenu', ev => { ev.preventDefault(); frMenuOuvre(ev, c); });
  c.addEventListener('wheel', ev => { ev.preventDefault(); const w = c.clientWidth, m = tDeX(ev.offsetX, w), k = ev.deltaY > 0 ? 1.25 : 0.8;
    const l = Math.max(20000, Math.min((P.t1 - P.t0) + 1200000, (vue1 - vue0) * k));
    vue0 = m - (m - vue0) / (vue1 - vue0) * l; vue1 = vue0 + l; dessineFrise(); }, { passive: false });
  c.addEventListener('dblclick', ev => {
    if (silMode) { const l = silLit(), tt0 = tDeX(ev.offsetX, c.clientWidth), z = l.find(q => tt0 >= q[0] && tt0 <= q[1]); if (z) { z[2] = SIL_SUITE[z[2]] || 's'; silEcrit(l); silFin(); return; } }
    vue0 = P.t0; vue1 = P.t1; dessineFrise(); });
}
// ------------------------------------------------------------ the zones drawn by hand, and the automatic ones made editable
// Four kinds: cut the sound (whatever the squelch says), keep the sound whole, force normal speed (×1) and force the fast replay — the last two correct the
// automatic zones (those kept at ×1 around what was heard, the rest sped up), which can also be taken over entirely to be stretched, moved or deleted by hand.
// Drawn on the timeline (the zones mode on: drag to make one; its edges or its body to change it), by a right click menu, or by seconds in the list; kept
// for this film, sent with the files (« sil », « act », « sup », « autoOff »), the preview follows.
let silMode = false, silPrise = null, silType = 's';
const SIL_TYPES = { s: ['✂', 'sil_coupe', 'rgba(255,90,90,.30)', '#FF5A5A'], g: ['✓', 'sil_garde', 'rgba(91,214,138,.28)', '#5BD68A'], n: ['▶', 'sil_n', 'rgba(79,139,255,.30)', '#4F8BFF'], v: ['⏩', 'sil_v', 'rgba(255,194,26,.30)', '#FFC21A'] };
const SIL_SUITE = { s: 'g', g: 'n', n: 'v', v: 's' };
function silCle() { return S ? S.ids.join(',') : ''; }
function silLit() { try { return (JSON.parse(localStorage.getItem('satme-journal-sil') || '{}')[silCle()]) || []; } catch (e) { return []; } }
function silEcrit(l) { try { const a = JSON.parse(localStorage.getItem('satme-journal-sil') || '{}'); if (l.length) a[silCle()] = l; else delete a[silCle()]; localStorage.setItem('satme-journal-sil', JSON.stringify(a)); } catch (e) {} }
function autoOff() { try { return !!(JSON.parse(localStorage.getItem('satme-journal-autooff') || '{}')[silCle()]); } catch (e) { return false; } }
function autoOffEcrit(v) { try { const a = JSON.parse(localStorage.getItem('satme-journal-autooff') || '{}'); if (v) a[silCle()] = 1; else delete a[silCle()]; localStorage.setItem('satme-journal-autooff', JSON.stringify(a)); } catch (e) {} }
function silRequete() { return silLit().filter(z => z[2] === 's' || z[2] === 'g').map(z => (z[2] === 'g' ? 'g:' : '') + Math.round(z[0]) + '-' + Math.round(z[1])).join(','); }
function zonesRequete(t) { return silLit().filter(z => z[2] === t).map(z => Math.round(z[0]) + '-' + Math.round(z[1])).join(','); }
/** The automatic zones (kept at normal speed around what was heard, the rest fast) as the replay has them: corrected by the zones forced by hand. */
function segCorriges() {
  let base = autoOff() ? [] : (S ? S.ps : []).flatMap(q => (q.segments || []).map(x => x.slice()));
  const l = silLit(), retire = (liste, d, f) => liste.flatMap(x => x[1] <= d || x[0] >= f ? [x] : [x[0] < d ? [x[0], d, x[2]] : null, x[1] > f ? [f, x[1], x[2]] : null].filter(Boolean));
  l.filter(z => z[2] === 'v' || z[2] === 'n').forEach(z => { base = retire(base, z[0], z[1]); base.push([z[0], z[1], z[2] === 'n' ? 1 : Math.max(2, +O.rapide || 10)]); });
  return base.sort((a, b) => a[0] - b[0]);
}
function silDessine(x, w, h) {
  // The automatic zones kept at ×1 (shown while the zones mode is on): a green outline, to be taken over and changed.
  if (silMode && !autoOff()) (S ? S.ps : []).forEach(q => (q.segments || []).forEach(sg => { if (sg[2] <= 1) { const a = tx(sg[0], w), b = tx(sg[1], w); x.strokeStyle = 'rgba(91,214,138,.95)'; x.setLineDash([4, 3]); x.lineWidth = 1.5; x.strokeRect(a, 3, Math.max(2, b - a), h - 20); x.setLineDash([]); } }));
  silLit().forEach(z => { const a = tx(z[0], w), b = tx(z[1], w), t = SIL_TYPES[z[2]] || SIL_TYPES.s;
    x.fillStyle = t[2]; x.fillRect(a, 2, Math.max(2, b - a), h - 18);
    x.fillStyle = t[3]; x.fillRect(a, 2, 3, h - 18); x.fillRect(b - 3, 2, 3, h - 18);
    if (silMode) { x.fillRect(a - 3, h / 2 - 8, 9, 16); x.fillRect(b - 6, h / 2 - 8, 9, 16); x.fillStyle = '#0B1016'; x.font = '10px system-ui'; x.textAlign = 'center'; x.fillText(t[0], (a + b) / 2, 14); } });
}
/** What the mouse is on: an edge (resize), the inside (move), or nothing (a new zone, of the chosen kind, begins there). */
function silPris(px, w) {
  const l = silLit(), tt = tDeX(px, w);
  for (let i = 0; i < l.length; i++) { const a = tx(l[i][0], w), b = tx(l[i][1], w);
    if (Math.abs(px - a) <= 9) return { i: i, mode: 'g' }; if (Math.abs(px - b) <= 9) return { i: i, mode: 'd' };
    if (px > a && px < b) return { i: i, mode: 'm', dx: tt - l[i][0] }; }
  l.push([Math.round(tt), Math.round(tt), silType]); silEcrit(l);
  return { i: l.length - 1, mode: 'd', neuf: true };
}
function silBouge(p, tt) {
  const l = silLit(), z = l[p.i]; if (!z) return;
  if (p.mode === 'g') z[0] = Math.min(tt, z[1] - 200); else if (p.mode === 'd') z[1] = Math.max(tt, z[0] + (p.neuf ? 0 : 200));
  else { const d = z[1] - z[0]; z[0] = tt - p.dx; z[1] = z[0] + d; }
  silEcrit(l); dessineFrise();
}
/** The gesture done: a zone under half a second is dropped; the list taken again. */
function silFin() { silEcrit(silLit().filter(z => z[1] - z[0] >= 500)); dessineFrise(); silListe(); }
/** A zone of [d] ms from [tt] (the chosen kind), by a menu or a button, without dragging. */
function silAjoute(tt, d) { const l = silLit(); l.push([Math.round(tt), Math.round(tt + (d || 5000)), silType]); silEcrit(l); silFin(); }
function silAutoPrends() {
  // The automatic zones at ×1 taken over as zones of one's own (merged), the automatic ones set aside: they can now be stretched, moved or deleted.
  const l = silLit().filter(z => z[2] !== 'n'), n = [];
  (S ? S.ps : []).flatMap(q => (q.segments || []).filter(x => x[2] <= 1)).sort((a, b) => a[0] - b[0]).forEach(x => { const d = n[n.length - 1]; if (d && x[0] <= d[1]) d[1] = Math.max(d[1], x[1]); else n.push([x[0], x[1], 'n']); });
  silEcrit(l.concat(n)); autoOffEcrit(true); silFin(); chronoAJour();
}
function silAutoRends() { silEcrit(silLit().filter(z => z[2] !== 'n' && z[2] !== 'v')); autoOffEcrit(false); silFin(); chronoAJour(); }
// The right click menu of the timeline.
function frMenuFerme() { const m = g('menuFrise'); if (m) m.remove(); }
function frMenuOuvre(ev, c) {
  frMenuFerme(); if (!P || !S) return;
  const w = c.clientWidth, tt = Math.round(tDeX(ev.offsetX, w)), l = silLit(), i = l.findIndex(z => tt >= z[0] && tt <= z[1]);
  const q = S.ps.find(z => z.id === P.id), m = q ? marqGet(q) : null;
  const items = [[SIL_TYPES[silType][0] + ' ' + T.sil_ici, () => silAjoute(tt, 5000)]];
  if (i >= 0) items.push(['✕ ' + T.sil_supprimer, () => { const a = silLit(); a.splice(i, 1); silEcrit(a); silFin(); }]);
  if (m) { items.push(['⏵ ' + T.mq_debut + ' ' + hms(tt), () => { marqChange(q, Math.min(tt, m[1] - 1000), m[1]); marqFin(); }]); items.push(['⏹ ' + T.mq_fin + ' ' + hms(tt), () => { marqChange(q, m[0], Math.max(tt, m[0] + 1000)); marqFin(); }]); }
  const d = el('div', { id: 'menuFrise', style: 'position:fixed;z-index:50;left:' + ev.clientX + 'px;top:' + ev.clientY + 'px;background:#131C24;border:1px solid #22303B;border-radius:8px;padding:4px;box-shadow:0 6px 24px rgba(0,0,0,.5)' },
    items.map(it => el('button', { type: 'button', class: 'bouton discret', text: it[0], style: 'display:block;width:100%;text-align:left;margin:2px 0', onclick: () => { frMenuFerme(); it[1](); } })));
  document.body.appendChild(d);
  const fermer = e2 => { if (!d.contains(e2.target)) { frMenuFerme(); document.removeEventListener('pointerdown', fermer, true); } }; setTimeout(() => document.addEventListener('pointerdown', fermer, true), 0);
}
function silListe() {
  const c = g('silListe'); if (!c || !S) return; c.innerHTML = '';
  const l = silLit(), ref = S.ps[0].de;
  if (!l.length) c.appendChild(el('div', { class: 'aide', text: T.sil_aucune }));
  l.forEach((z, i) => {
    const num = (k, lib) => { const n = el('input', { type: 'number', step: 1, value: Math.round((z[k] - ref) / 1000), title: lib, style: 'width:5.5em;flex:none;text-align:right;font-variant-numeric:tabular-nums' });
      n.oninput = () => { const a = silLit(); if (a[i]) { a[i][k] = ref + (+n.value || 0) * 1000; silEcrit(a); dessineFrise(); } };
      n.onchange = () => { chronoAJour(); }; return n; };
    const t = SIL_TYPES[z[2]] || SIL_TYPES.s;
    const type = el('button', { type: 'button', class: 'bouton', text: t[0] + ' ' + T[t[1]], style: 'width:9.5em;flex:none;text-align:left;border-left:4px solid ' + t[3], onclick: () => { const a = silLit(); a[i][2] = SIL_SUITE[a[i][2]] || 's'; silEcrit(a); dessineFrise(); silListe(); chronoAJour(); } });
    c.appendChild(el('div', { style: 'display:flex;align-items:center;gap:6px;height:30px' }, [type, el('span', { class: 'aide', text: T.sil_debut, style: 'flex:none' }), num(0, T.sil_debut), el('span', { class: 'aide', text: T.sil_fin, style: 'flex:none' }), num(1, T.sil_fin),
      el('button', { type: 'button', class: 'bouton discret', text: '✕', title: T.sil_supprimer, style: 'flex:none', onclick: () => { const a = silLit(); a.splice(i, 1); silEcrit(a); dessineFrise(); silListe(); chronoAJour(); } })]));
  });
}
function blocSil(p) {
  p.appendChild(titreBloc(T.sil_titre));
  const type = el('select', { onchange: ev => { silType = ev.target.value; } }, ['s', 'g', 'n', 'v'].map(k => el('option', { value: k, text: SIL_TYPES[k][0] + ' ' + T[SIL_TYPES[k][1]] })));
  type.value = silType;
  const b = el('button', { type: 'button', class: 'bouton', title: T.sil_aide_bouton, onclick: () => {
    silMode = !silMode; b.textContent = silMode ? T.sil_arret : T.sil_dessiner; b.classList.toggle('primaire', silMode);
    const fr = g('frise'); if (fr) fr.style.cursor = silMode ? 'crosshair' : ''; dessineFrise(); } });
  b.textContent = silMode ? T.sil_arret : T.sil_dessiner; b.classList.toggle('primaire', silMode);
  p.appendChild(el('div', { class: 'commandes' }, [b, type]));
  p.appendChild(el('div', { class: 'commandes' }, [el('button', { type: 'button', class: 'bouton', text: '+ ' + T.sil_curseur, onclick: () => silAjoute(t, 5000) }),
    el('button', { type: 'button', class: 'bouton', text: T.sil_auto_prends, title: T.sil_auto_aide, onclick: () => silAutoPrends() }),
    el('button', { type: 'button', class: 'bouton discret', text: '↺ ' + T.sil_auto_rends, onclick: () => silAutoRends() })]));
  p.appendChild(el('div', { id: 'silListe' })); p.appendChild(el('div', { class: 'aide', text: T.sil_aide }));
  silListe();
}

// ------------------------------------------------------------ the two markers: where the pass begins and ends (in place of its AOS and LOS)
// Before the first the replay runs fast, between them at the pass's pace, after the second fast again, to the end of the film's range.
// Kept per film (this session's passes); by default each pass's AOS and LOS, so the films already set are unchanged.
let marqPrise = null;
function marqRequete() { const m = marqLit(), o = {}; (S ? S.ps : []).forEach(q => { if (m[q.id]) { const v = marqGet(q); o[q.id] = v; } }); return Object.keys(o).length ? JSON.stringify(o) : ''; }
function marqCle() { return S ? S.ids.join(',') : ''; }
function marqLit() { try { return (JSON.parse(localStorage.getItem('satme-journal-marq') || '{}')[marqCle()]) || {}; } catch (e) { return {}; } }
function marqEcrit(m) { try { const a = JSON.parse(localStorage.getItem('satme-journal-marq') || '{}'); if (Object.keys(m).length) a[marqCle()] = m; else delete a[marqCle()]; localStorage.setItem('satme-journal-marq', JSON.stringify(a)); } catch (e) {} }
/** The window of a pass (the film's range around it). */
function marqFenetre(q) { return (S.segs || []).find(w => q.de >= w[0] && q.de <= w[1]) || [q.de, q.a]; }
function marqGet(q) { const m = marqLit()[q.id]; if (!m) return [q.de, q.a]; const f = marqFenetre(q); const d = Math.max(f[0], Math.min(m[0], f[1] - 1000)); return [d, Math.max(d + 1000, Math.min(m[1], f[1]))]; }
function marqChange(q, d, f) {
  const w = marqFenetre(q); d = Math.max(w[0], Math.min(d, w[1] - 1000)); f = Math.max(d + 1000, Math.min(f, w[1]));
  const m = marqLit(); if (d === q.de && f === q.a) delete m[q.id]; else m[q.id] = [Math.round(d), Math.round(f)]; marqEcrit(m);
}
function marqPris(px, w) {
  if (!P || !S) return null; const q = S.ps.find(z => z.id === P.id); if (!q) return null; const m = marqGet(q);
  const a = Math.abs(px - tx(m[0], w)), b = Math.abs(px - tx(m[1], w));
  if (Math.min(a, b) > 12) return null; return { q: q, cote: a <= b ? 0 : 1 };
}
function marqBouge(p, tt) { const m = marqGet(p.q); if (p.cote === 0) marqChange(p.q, Math.min(tt, m[1] - 1000), m[1]); else marqChange(p.q, m[0], Math.max(tt, m[0] + 1000)); piecesAllure(); dessineFrise(); majMarq(); marqRafraichit(); }
/**
 * The change done: the paces taken again and the fields refreshed IN PLACE (the panel is never rebuilt: nothing moves under the
 * mouse); the film's length asked again a moment after the last change.
 */
let marqChamps = [], marqMinuteur = null;
function marqFin() {
  piecesAllure(); dessineFrise(); majMarq(); marqRafraichit();
  clearTimeout(marqMinuteur); marqMinuteur = setTimeout(chronoAJour, 300);
}
function marqRafraichit() {
  marqChamps.forEach(c => { const m = marqGet(c.q); c.inD.value = Math.round((m[0] - c.q.de) / 1000); c.inF.value = Math.round((m[1] - c.q.a) / 1000); c.txD.textContent = hms(m[0]); c.txF.textContent = hms(m[1]); });
}
/** A button that repeats while it is held (after 350 ms, every 80 ms); the mouse stays where it is, the layout does not change. */
function boutonRepete(texte, titre, action) {
  const b = el('button', { type: 'button', class: 'bouton', text: texte, title: titre, style: 'width:2.4em;padding:2px 0;flex:none' });
  let a = null, r = null;
  const stop = () => { clearTimeout(a); clearInterval(r); a = r = null; };
  b.addEventListener('pointerdown', ev => { ev.preventDefault(); action(); a = setTimeout(() => { r = setInterval(action, 80); }, 350); });
  ['pointerup', 'pointerleave', 'pointercancel', 'blur'].forEach(n => b.addEventListener(n, stop));
  b.addEventListener('keydown', ev => { if (ev.key === 'Enter' || ev.key === ' ') { ev.preventDefault(); action(); } });
  return b;
}
function marqDessine(x, w, h) {
  if (!P || !S) return; const q = S.ps.find(z => z.id === P.id); if (!q) return; const m = marqGet(q);
  [[m[0], '#5BD68A', 0], [m[1], '#FF6B6B', 1]].forEach(a => {
    const px = tx(a[0], w); x.fillStyle = a[1]; x.fillRect(px - 1, 0, 2, h - 14);
    x.beginPath(); x.moveTo(px - 6, 0); x.lineTo(px + 6, 0); x.lineTo(px, 9); x.closePath(); x.fill();
    x.font = '10px system-ui'; x.textAlign = a[2] ? 'right' : 'left'; x.fillText(hms(a[0]), px + (a[2] ? -4 : 4), 20);
  });
}
/** The badge on the preview: the markers' times and where the replay is. */
function majMarq() {
  const e = g('marqInfo'); if (!e) return;
  if (!(window.SATME_PC && S && P)) { e.classList.remove('on'); return; }
  const q = S.ps.find(z => z.id === P.id); if (!q) { e.classList.remove('on'); return; }
  const m = marqGet(q), ph = t < m[0] ? T.mq_avant : t <= m[1] ? T.mq_pendant : T.mq_apres;
  e.textContent = '⏵ ' + hms(m[0]) + '  ⏹ ' + hms(m[1]) + ' · ' + ph; e.classList.add('on');
}
/** The panel's block: each pass's two markers by value (± seconds from its AOS and its LOS); fixed widths, nothing shifts when a value changes. */
function blocMarq(p) {
  p.appendChild(titreBloc(T.mq_titre));
  marqChamps = [];
  S.ps.forEach(q => {
    const m = marqGet(q), c = { q: q };
    const pas = (cote, d) => { const cur = marqGet(q), v = (cote === 0 ? cur[0] : cur[1]) + d * 1000; if (cote === 0) marqChange(q, Math.min(v, cur[1] - 1000), cur[1]); else marqChange(q, cur[0], Math.max(v, cur[0] + 1000)); marqFin(); };
    const ligne = (cote, lib) => {
      const i = el('input', { type: 'number', min: -3600, max: 3600, step: 1, value: 0, title: lib, style: 'width:5.2em;flex:none;text-align:right;font-variant-numeric:tabular-nums' });
      i.oninput = () => { const ref = cote === 0 ? q.de : q.a, cur = marqGet(q), v = ref + (+i.value || 0) * 1000; if (cote === 0) marqChange(q, Math.min(v, cur[1] - 1000), cur[1]); else marqChange(q, cur[0], Math.max(v, cur[0] + 1000)); piecesAllure(); dessineFrise(); majMarq(); clearTimeout(marqMinuteur); marqMinuteur = setTimeout(() => { chronoAJour(); marqRafraichit(); }, 500); };
      const tx = el('span', { class: 'aide', style: 'width:5.5em;flex:none;font-variant-numeric:tabular-nums;text-align:right' });
      if (cote === 0) { c.inD = i; c.txD = tx; } else { c.inF = i; c.txF = tx; }
      return el('div', { style: 'display:flex;align-items:center;gap:6px;height:30px' }, [el('span', { text: lib, style: 'width:9em;flex:none;overflow:hidden;white-space:nowrap;text-overflow:ellipsis' }), tx, boutonRepete('−', '−1 s', () => pas(cote, -1)), i, boutonRepete('+', '+1 s', () => pas(cote, 1)), el('span', { class: 'aide', text: 's', style: 'flex:none' })]);
    };
    p.appendChild(el('div', { class: 'stz-zone' }, [el('b', { text: q.sat + ' ' + hms(q.de) }), ligne(0, T.mq_debut), ligne(1, T.mq_fin),
      el('button', { type: 'button', class: 'bouton discret', text: '↺ ' + T.mq_defaut, onclick: () => { const e = marqLit(); delete e[q.id]; marqEcrit(e); marqFin(); } })]));
    marqChamps.push(c);
  });
  marqRafraichit();
  p.appendChild(el('div', { class: 'aide', text: T.mq_aide }));
}
function zoomSur(r) { const l = r[1] - r[0]; vue0 = r[0] - l * 0.3; vue1 = r[1] + l * 0.3; }

// ------------------------------------------------------------ the replay: the files' paces, the sound where they run in real time
let morceauJoue = '', dernier = 0, allureVue = 1;
function morceauA(tt) { return P ? P.sons.findIndex(s => tt >= s.o + s.an && tt < s.o + s.du) : -1; }
/**
 * The paces (real time per time shown), as the station's files have them ([SessionRenduPc.Allure]): stretches each at
 * its pace — « Hors passage » outside AOS → LOS (the margins, between two in « continu »), « Pendant le passage » from
 * the AOS to the LOS, a picture or a contact coming, a contact heard with the sound (real time); with the accelerated
 * replay, its stretches' paces in the passes instead (normal: real time, else faster), the margins at « Hors passage ».
 */
function piecesAllure() {
  if (!S) return;
  const f = S.segs, continu = S.mode === 'continu', v = { hors: +O.vHors, passage: Math.max(1, +O.vPassage), image: Math.max(.5, +O.vImage) };
  let imposes = null;
  if (O.accelere) { imposes = segCorriges(); }
  const ecoute = O.avecSon ? S.ecoute : [], dans = m => f.some(w => m >= w[0] && m <= w[1]);
  // The passes themselves, AOS to LOS (merged when they overlap).
  const pp = [];
  S.ps.map(q => { const m = marqGet(q); return [m[0], m[1] + 1]; }).sort((x, y) => x[0] - y[0]).forEach(q => { const d = pp[pp.length - 1]; if (d && q[0] <= d[1]) d[1] = Math.max(d[1], q[1]); else pp.push(q.slice()); });
  S.passes = pp;
  const passe = m => pp.some(q => m >= q[0] && m < q[1]);
  const bornes = new Set();
  f.forEach(w => { bornes.add(w[0]); bornes.add(w[1] + 1); });
  pp.forEach(q => q.forEach(x => { if (f.some(w => x > w[0] && x <= w[1])) bornes.add(x); }));
  (imposes || S.actifs.concat(ecoute)).forEach(a => { if (f.some(w => a[0] <= w[1] && a[1] >= w[0])) { bornes.add(a[0]); bornes.add(a[1] + 1); } });
  const b = [...bornes].sort((x, y) => x - y), l = [];
  for (let k = 0; k < b.length - 1; k++) {
    const m = Math.floor((b[k] + b[k + 1]) / 2), de = (q => m >= q[0] && m <= q[1]), base = passe(m) ? v.passage : v.hors;
    let r;
    if (!dans(m)) { if (!continu) continue; r = v.hors; }
    else if (imposes) { const s = imposes.find(q => de(q) && (passe(m) || q[2] <= 1)); r = s ? Math.max(1, s[2]) : base; }
    else r = ecoute.some(de) ? Math.min(1, v.image) : S.actifs.some(de) ? v.image : base;
    const d = l[l.length - 1];
    if (d && d[2] === r && d[1] === b[k]) d[1] = b[k + 1]; else l.push([b[k], b[k + 1], r]);
  }
  l.forEach(q => { q[3] = coutA(q[0]); q[4] = coutA(q[1]); });
  S.pieces = l;
}
/** [tt] on the weighed scale: the pace changes by 2 a second inside the passes (gently), by 10 outside (quickly). */
function coutA(tt) {
  let dedans = 0;
  (S.passes || []).forEach(q => { if (tt > q[0]) dedans += Math.min(tt, q[1]) - q[0]; });
  return (2 * dedans + 10 * (tt - S.segs[0][0] - dedans)) / 1000;
}
/** The pace at [tt]: the lowest of each stretch's plus its weighed distance — slowing down before a slower one, so none is jumped over. */
function allureA(tt) {
  let r = Infinity;
  const c = coutA(tt), c1 = coutA(tt + 1);
  (S.pieces || []).forEach(q => { const d = tt < q[0] ? q[3] - c : tt >= q[1] ? c1 - q[4] : 0; r = Math.min(r, q[2] + d); });
  return isFinite(r) ? r : +O.vPassage;
}
/** The sound heard here: the pass shown's recording, where the time runs in real time (as the video: never sped up nor slowed), the sound asked. */
function ecouteIci(tt) { return !!(O.avecSon && P && !S.trans && morceauA(tt) >= 0 && (C ? chSon(C, allureVue) : allureA(tt) <= 1.0001)); }
function synchro() {
  synchroVoix();
  const a = g('son'), i = morceauA(t);
  if (!joue || !ecouteIci(t)) { if (!a.paused) a.pause(); return; }
  const s = P.sons[i], pos = (t - s.o) / 1000, cle = P.id + '#' + i;
  volumeBruit(a, t);
  // On the timeline: at the frames' pace (real time, or sped up to ×4 with its pitch kept), as the video plays it.
  if (C) chAudio(a, allureVue);
  if (morceauJoue !== cle) { morceauJoue = cle; a.src = url('/son', { id: P.id, n: s.n }); if (C) chAudio(a, allureVue); else a.playbackRate = vitesse;
    a.addEventListener('loadedmetadata', () => { a.currentTime = (t - s.o) / 1000; if (C) chAudio(a, allureVue); a.play().catch(() => {}); }, { once: true }); return; }
  if (Math.abs(a.currentTime - pos) > (C ? 0.6 * Math.max(1, allureVue) : 0.6)) a.currentTime = pos;
  if (a.paused) a.play().catch(() => {});
}
/**
 * The time runs: at the paces, × the speed chosen; where it runs in real time with the sound, on the audio's clock.
 * Passes in a row: at a window's end a short turn to the next one; continuous: the time runs on between them.
 */
function boucle(now) {
  if (!joue || !S) return;
  const dt = Math.min(now - (dernier || now), 100); dernier = now;
  // SatMe-PC: the video's own timeline, frame for frame.
  if (C) { avanceChrono(dt); if (!joue) return; synchro(); maj(); requestAnimationFrame(boucle); return; }
  const fin = S.segs[S.segs.length - 1][1];
  if (S.mode !== 'continu' && S.trans) {
    S.trans -= dt; if (S.trans <= 0) { S.trans = 0; t = S.segs[S.i + 1][0]; passeA(S.i + 1); }
  } else {
    const a = g('son'), mi = morceauA(t);
    allureVue = allureA(t);
    if (ecouteIci(t) && morceauJoue === P.id + '#' + mi && !a.paused && a.readyState >= 2) t = P.sons[mi].o + a.currentTime * 1000;
    else t += dt * vitesse * allureVue;
    if (S.mode !== 'continu') {
      if (t >= S.segs[S.i][1] && S.i < S.segs.length - 1) { t = S.segs[S.i][1]; S.trans = O.transition * 1000; }
    } else if (indexA(t) !== S.i) passeA(indexA(t));
  }
  if (t >= fin && !S.trans) { t = fin; arrete(); return; }
  synchro();
  maj();
  requestAnimationFrame(boucle);
}
async function bascule() {
  if (joue) { arrete(); return; }
  if (window.SATME_PC && !C) await chargeChrono();
  if (!S) return;
  const fini = C ? tau >= C.tt.length / C.fps - 1e-6 || chEtat(C, tau).fin : t >= S.segs[S.segs.length - 1][1];
  if (fini) { S.trans = 0; S.vues = 0; if (g('sGalerie')) g('sGalerie').innerHTML = ''; t = S.segs[0][0]; tau = 0; passeA(0); }
  else if (C && !S.trans) tau = chVideo(C, t);
  joue = true; dernier = 0; synchro(); requestAnimationFrame(boucle); maj();
}
/**
 * The preview on the video's timeline: [dt] ms of play, the frame it reaches — in a pass (its time between two frames),
 * turning to the next pass (the old one held while the globe turns), between two (« continu »).
 */
function avanceChrono(dt) {
  tau += dt / 1000;
  const e = chEtat(C, tau);
  allureVue = e.allure;
  if (e.kind === 't') {
    const j = Math.max(0, e.i - 1);
    if (S.i !== j) passeA(j);
    t = S.segs[j][1]; S.trans = Math.max(1, e.trans);
  } else {
    if (S.trans) S.trans = 0;
    t = e.t;
    if (S.i !== e.i && S.ps[e.i]) passeA(e.i);
  }
  if (e.fin) { S.trans = 0; arrete(); }
}
/** SatMe-PC: the video's timeline asked again (the options changed), a moment later. */
function chronoAJour() {
  if (!window.SATME_PC || !S) return;
  clearTimeout(chronoMin); chronoMin = setTimeout(() => { chargeChrono(); }, 250);
}
/** The words the files are asked with, the same for the preview's timeline (« /chronologie ») and the files (« /fabrique-session »). */
function chronoParams() { return chApercu(parametresRendu('video')); }
async function chargeChrono() {
  if (!window.SATME_PC || !S) return C;
  const q = chronoParams(), cle = chCle(q), s = S, n = ++chronoN;
  if (C && cle === Ccle) { majDuree(); return C; }
  let c = null;
  try { c = await lire('/chronologie', q); } catch (x) {}
  if (S !== s || n !== chronoN) return C;
  if (!c || !c.ok) { C = null; Ccle = ''; majDuree(); return null; }
  C = chDecode(c); Ccle = cle;
  if (!S.trans) tau = chVideo(C, t);
  dessineFrise(); majDuree();
  return C;
}
/** « Durée de la vidéo : 1 min 42 s »: the timeline's own length, cards included — for the file asked (a stretch chosen: its own). */
async function majDuree() {
  const l = [...document.querySelectorAll('.duree-video')]; if (!l.length || !S) return;
  let c = C;
  const q = chApercu(parametresRendu('video'));
  if (deQuoi === 'sel' && sel) { q.de = Math.round(sel[0]); q.a = Math.round(sel[1]); try { c = await lire('/chronologie', q); } catch (x) { c = null; } }
  const texte = !c || !c.ok ? '' : tf('duree_video', chDuree(c.secondes)) +
    (c.debut + c.fin > 0 ? ' (' + tf('duree_cartes', chDuree((c.debut + c.fin) / c.fps)) + ')' : '');
  l.forEach(x => { x.textContent = texte; });
}
function arrete() { joue = false; const a = g('son'); if (a && !a.paused) a.pause(); synchroVoix(); if (S && P) maj(); }
function cherche(tt) {
  const lo = Math.min(S.segs[0][0], S.ps[0].t0), hi = Math.max(S.segs[S.segs.length - 1][1], S.ps[S.ps.length - 1].t1);
  t = Math.max(lo, Math.min(hi, tt)); S.trans = 0; S.vues = 0; if (g('sGalerie')) g('sGalerie').innerHTML = '';
  if (C) tau = chVideo(C, t);
  if (indexA(t) !== S.i) passeA(indexA(t));
  if (t < vue0 || t > vue1) { const l = vue1 - vue0; vue0 = t - l / 2; vue1 = vue0 + l; }
  if (joue) synchro(); maj();
}
let carteMs = 0;
function maj() {
  if (!S || !P || !g('ecran')) return;
  majHeureContact();
  majCiel(); majMoment(); dessineFrise(); majSstv(); majDonnees();
  // The map, redrawn a few times a second during the replay (its tiles are pictures).
  if (O.vue === 'carte' && performance.now() - carteMs > 120) { carteMs = performance.now(); dessineCarte(); }
  g('lecture').textContent = joue ? '⏸ ' + T.pause : '▶ ' + T.lecture;
  g('position').textContent = (S.ps.length > 1 ? tf('s_passage', S.i + 1, S.ps.length) + ' · ' : '') +
    (t < P.de ? tf('s_aos_dans', mmss(P.de - t)) : t > P.a ? T.s_apres_los + ' + ' + mmss(t - P.a) : duree(t - P.de) + ' / ' + duree(P.a - P.de)) +
    (joue && !S.trans ? ((C ? chReel(allureVue) : allureVue <= 1.0001) ? '' : ' · ×' + facteur(C ? allureVue : allureVue * vitesse)) : '');
  const s = g('selection'); s.innerHTML = '';
  if (sel) { s.appendChild(el('span', { text: tf('selection', hms(sel[0]), hms(sel[1]), duree(sel[1] - sel[0])) }));
    s.appendChild(el('button', { class: 'discret', text: T.effacer, onclick: () => { sel = null; deQuoi = 'tout'; maj(); if (onglet === 'fabriquer') panneau(); } })); }
  majSession();
}
document.addEventListener('keydown', ev => {
  if (!S || !P || ['INPUT', 'SELECT', 'TEXTAREA'].includes(document.activeElement.tagName)) return;
  if (ev.code === 'Space') { ev.preventDefault(); bascule(); }
  else if (ev.key === 'ArrowLeft') { ev.preventDefault(); cherche(t - (ev.shiftKey ? 30000 : 5000)); }
  else if (ev.key === 'ArrowRight') { ev.preventDefault(); cherche(t + (ev.shiftKey ? 30000 : 5000)); }
});
window.addEventListener('resize', () => { if (S && P) { dessineFrise(); dessineCarte(); dessineCadre(); majSstv(); majElements(); maj(); } });

// ------------------------------------------------------------ several passes: chosen by satellite and dates
const jourLocal = tt => { const d = new Date(tt); return d.getFullYear() + '-' + p2(d.getMonth() + 1) + '-' + p2(d.getDate()); };
/** The session's form (satellite, dates), filled from [pre] (an SSTV event, a pass's days) or the last week of the satellite. */
function construitSession(pre) {
  arrete(); P = null; S = null; dessineListe();
  const v = g('vue'); v.innerHTML = '';
  const sats = [...new Set(passages.map(p => p.sat))].sort();
  const sat = el('select', { id: 'sSat' }, sats.map(s => el('option', { value: s, text: s })));
  sat.value = pre && pre.sat && sats.includes(pre.sat) ? pre.sat : (filtre || (sats.includes('ISS') ? 'ISS' : sats[0] || ''));
  const dernier = Math.max(0, ...passages.filter(p => p.sat === sat.value).map(p => p.de)) || Date.now();
  const de = el('input', { type: 'date', id: 'sDe', value: jourLocal(pre && pre.de ? pre.de : dernier - 6 * 86400000) });
  const a = el('input', { type: 'date', id: 'sA', value: jourLocal(pre && pre.a ? pre.a : dernier) });
  const img = el('input', { type: 'checkbox', id: 'sImg' }); img.checked = !(pre && pre.images === false);
  v.appendChild(el('div', { class: 'session-f' }, [el('b', { text: T.s_titre }), el('span', { class: 'aide', text: T.s_sat }), sat, el('span', { class: 'aide', text: T.s_de }), de,
    el('span', { class: 'aide', text: T.s_a }), a, el('label', { class: 'aide' }, [img, document.createTextNode(' ' + T.s_images)]),
    el('button', { class: 'primaire', text: T.s_animer, onclick: () => chargeSession() })]));
  v.appendChild(el('div', { id: 'sZone' }, [el('p', { class: 'aide', text: T.session_aide })]));
  if (pre && pre.lance) chargeSession();
}
/** The passes chosen, in the editor under the form. */
function chargeSession() {
  const sat = g('sSat').value, de = new Date(g('sDe').value + 'T00:00:00').getTime(), a = new Date(g('sA').value + 'T23:59:59').getTime();
  const l = passages.filter(p => p.sat === sat && p.de >= de && p.de <= a && (!g('sImg').checked || p.i > 0)).sort((x, y) => x.de - y.de).slice(0, 150);
  const z = g('sZone'); z.innerHTML = '';
  if (!l.length) { z.appendChild(el('p', { class: 'aide', text: T.s_aucun })); return; }
  return ouvreEditeur(l.map(p => p.id), { zone: z });
}
/* The companions chosen (the station's favourites), going round with the satellite. */
function compagnons() {
  const sat = S ? S.sat : null; if (!sat || !window.SATME_PC) return;
  const l = (FAV || []).filter(s => O.autres.includes(s.nom) && s.nom !== sat);
  Orbites.compagnons(l, O.tachesAutres);
}
function allerPassage(i) { cherche(S.segs[i][0]); }
/** A zoom's slider (the globe's size as the files have it: 1, 85 % of the view's height), its value beside it. */
function curseurZoom(cle, lib) {
  const v = el('b'), r = el('input', { type: 'range', min: .5, max: 3, step: .05 });
  const l = el('label', { class: 's-curseur' }, [el('span', { text: lib }), r, v]);
  l.montre = () => { r.value = O[cle]; v.textContent = '×' + (+O[cle]).toFixed(2); };
  r.oninput = () => { O[cle] = +r.value; garde(); l.montre(); };
  l.montre(); zoomsAffiches.push(l);
  return l;
}
let zoomsAffiches = [];
function montreZooms() { zoomsAffiches = zoomsAffiches.filter(z => document.body.contains(z)); zoomsAffiches.forEach(z => z.montre()); }
/**
 * How much of the pass's zoom at [tt] (1 in a pass, 0 far from it): by the seconds of play still to go to the nearest
 * pass, the speed slowing down as it comes (its speed plus 10 per second away, « Hors passage » at most), over 1.5 s —
 * as the files work it out.
 */
function partPassage(tt, l) {
  let d = Infinity;
  (l || S.ps.map(q => [q.de, q.a])).forEach(q => { d = Math.min(d, tt < q[0] ? q[0] - tt : tt > q[1] ? tt - q[1] : 0); });
  if (!isFinite(d)) return 1;
  const vp = Math.max(1, +O.vPassage), vh = +O.vHors, x = d / 1000, rampe = (vh - vp) / 10;
  const s = vh <= vp ? x / vh : x <= rampe ? Math.log((vp + 10 * x) / vp) / 10 : Math.log(vh / vp) / 10 + (x - rampe) / vh;
  return Math.max(0, Math.min(1, 1 - s / 1.5));
}
/** The globe's size now: eased from the zoom outside to the pass's; going from one pass to the next (« passages »), out and back in. */
function zoomSession() {
  let k;
  if (S.mode !== 'continu' && S.trans) {
    // Turning to the next pass: out, then back in to where its window starts (far still when its margin is long).
    const f = Math.max(0, Math.min(1, 1 - S.trans / (O.transition * 1000))), n = S.segs[S.i + 1] ? S.i + 1 : S.i;
    k = (1 - Math.sin(Math.PI * f)) * partPassage(f < .5 ? S.segs[S.i][1] : S.segs[n][0]);
  } else k = partPassage(t);
  return zoomDe(k);
}
function zoomDe(k) { const dx = (1 - Math.cos(Math.PI * k)) / 2; return O.zHors * Math.pow(O.zPassage / O.zHors, dx); }
/* The wheel on the globe: the zoom of the moment (the pass's in one, the other outside). */
function moletteSession(sg) {
  if (!S) return;
  const cle = partPassage(t) >= .5 && !(S.mode !== 'continu' && S.trans) ? 'zPassage' : 'zHors';
  O[cle] = Math.max(.5, Math.min(3, Math.round(O[cle] * (1 - sg * .08) * 20) / 20)); garde();
  montreZooms();
}
/* Several passes' strip: the passes end to end (the hours between them left out), the pictures as ticks. */
function xSession(tt) { let x = 0; for (const q of S.segs) { if (tt <= q[1]) return (x + Math.max(0, tt - q[0])) / S.duree; x += q[1] - q[0]; } return 1; }
function chercheSession(f) {
  let reste = f * S.duree;
  for (let i = 0; i < S.segs.length; i++) { const q = S.segs[i], l = q[1] - q[0]; if (reste <= l || i === S.segs.length - 1) { cherche(q[0] + Math.min(l, reste)); return; } reste -= l; }
}
/** « 2.5 », « 20 »: a pace as the page shows it. */
function facteur(x) { return x < 10 ? (+x).toFixed(1).replace(/\.0$/, '') : String(Math.round(x)); }
/**
 * A speed's slider, from [min] to [max] on a log scale (×10 000 and ×2 both within reach), its value beside it;
 * [entier]: whole values only; [apres]: told once it moved (the timeline is asked again by [garde]).
 */
function curseurVitesse(cle, lib, min, max, entier, apres) {
  const lmin = Math.log(min), lmax = Math.log(max), v = el('b'), r = el('input', { type: 'range', min: 0, max: 1000, step: 1 });
  const montre = () => { v.textContent = '×' + facteur(+O[cle]); };
  r.value = Math.round((Math.log(Math.max(min, Math.min(max, +O[cle]))) - lmin) / (lmax - lmin) * 1000);
  r.oninput = () => { const x = Math.exp(lmin + (lmax - lmin) * r.value / 1000); O[cle] = x < 10 && !entier ? Math.round(x * 2) / 2 : x < 100 ? Math.round(x) : Math.round(x / 10) * 10; garde(); montre(); piecesAllure(); };
  if (apres) r.onchange = apres;
  montre();
  return el('label', { class: 's-curseur' }, [el('span', { text: lib }), r, v]);
}
function curseurPause() {
  const v = el('b'), r = el('input', { type: 'range', min: .5, max: 6, step: .1, value: O.transition });
  const montre = () => { v.textContent = (+O.transition).toFixed(1) + ' s'; };
  r.oninput = () => { O.transition = +r.value; garde(); montre(); }; montre();
  return el('label', { class: 's-curseur' }, [el('span', { text: T.s_entre_pause }), r, v]);
}
/**
 * The files' cards, here too: the opening one before the start (« Ouvrir sur un titre »: the pass's, or the passes'),
 * the next pass's while turning to it (passes in a row), the pictures once it is over (« Finir sur un bilan »).
 */
function carteSession() {
  const c = g('sCarte'); if (!c) return;
  c.style.setProperty('--police', O.police);
  const debut = S.segs[0][0], fin = S.segs[S.segs.length - 1][1], q0 = S.ps[0], qn = S.ps[S.ps.length - 1], seul = S.ps.length === 1;
  const jourSeul = tt => jour(tt).replace(/ \d\d:\d\dZ?$/, '');
  let cle = '', kids = null, mosaique = false, bilan = false;
  if (O.ouverture && !joue && t <= debut) {
    cle = 'o|' + S.titre + '|' + O.locator;
    kids = [el('b', { text: S.titre || (seul ? q0.sat : 'Session SSTV · ' + S.sat) }), S.titre ? el('div', { class: 'sat', text: S.sat }) : null,
      el('div', { text: seul ? jour(q0.de) + ' · ' + tf('duree', duree(q0.a - q0.de), q0.el) : jourSeul(q0.de) + ' → ' + jourSeul(qn.a) }),
      seul ? null : el('div', { class: 'sstv', text: tf('s_resume', S.ps.length, S.images.length) }),
      O.locator ? el('div', { class: 'sat', text: [q0.indicatif, q0.loc].filter(v => v).join(' · ') }) : null].filter(x => x);
  } else if (S.mode !== 'continu' && S.trans && S.ps[S.i + 1]) {
    const q = S.ps[S.i + 1], haut = (q.pts || []).reduce((m, x) => x[2] > m ? x[2] : m, 0);
    cle = 't|' + S.i;
    kids = [el('b', { text: tf('s_passage', S.i + 2, S.ps.length) }), el('div', { text: jour(q.de) + ' · ' + Math.round(haut) + '°' })];
  } else if (O.recap && !joue && t >= fin && window.SATME_PC) {
    // SatMe-PC: the video's own closing card, drawn by the station with the same words (« /bilan »).
    const q = chApercu(parametresRendu('video'));
    cle = 'b|' + chCle(q) + '|' + tourVersion; bilan = true;
    kids = [el('img', { src: url('/bilan', q), alt: T.recap })];
  } else if (O.recap && !joue && t >= fin && S.images.length) {
    cle = 'm|' + S.images.length; mosaique = true;
    kids = [el('b', { text: S.titre || (seul ? q0.sat : 'Session SSTV · ' + S.sat) }), el('div', { class: 'grille' }, S.images.map(m =>
      el('figure', {}, [el('img', { src: url('/image', { f: m.f, id: m.pid, n: tourVersion }), alt: '' }), el('figcaption', { text: hms(m.a).slice(0, 5) })])))];
  }
  if (c.dataset.cle === cle) return;
  c.dataset.cle = cle; c.innerHTML = ''; c.className = bilan ? 'bilan' : mosaique ? 'mosaique' : '';
  c.style.display = kids ? 'block' : 'none';
  if (kids) kids.forEach(k => c.appendChild(k));
  if (mosaique) {
    // Without SatMe-PC: the pictures in a grid, their proportions kept, never enlarged more than 1.5× (their time under each).
    const e = g('ecran'), W = e.clientWidth * .86 - 44, H = e.clientHeight * .86 - 70, n = S.images.length;
    let l = 40;
    for (let k = 1; k <= n; k++) { const r = Math.ceil(n / k), x = Math.min((W - 6 * (k - 1)) / k, ((H - r * 20) / r) * 4 / 3); if (x > l) l = x; }
    c.style.setProperty('--l', Math.floor(l) + 'px');
  }
}
/* The size of the files' texts (the caption band's times, the cards): a slider, its value beside it. */
function curseurPolice(apres) {
  const v = el('b', { text: '×' + (+O.police).toFixed(1) });
  const r = el('input', { type: 'range', min: .6, max: 2.5, step: .1, value: O.police, oninput: ev => { O.police = +ev.target.value; v.textContent = '×' + O.police.toFixed(1); garde(); if (apres) apres(); } });
  return el('label', { class: 'rangee s-curseur' }, [el('span', { text: T.police }), r, v]);
}
/** A margin's slider (0 to 30 min, by half minutes then minutes), its value beside it. */
function curseurMarge(cle, lib) {
  const pas = [0, .25, .5, 1, 1.5, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30], v = el('b');
  const r = el('input', { type: 'range', min: 0, max: pas.length - 1, step: 1 });
  const montre = () => { const x = +O[cle] || 0; v.textContent = x < 1 ? Math.round(x * 60) + ' s' : String(x).replace('.', document.documentElement.lang === 'en' ? '.' : ',') + ' min'; };
  r.value = pas.reduce((b, x, i) => Math.abs(x - O[cle]) < Math.abs(pas[b] - O[cle]) ? i : b, 0);
  r.oninput = () => { O[cle] = pas[+r.value]; garde(); montre(); margesChangees(); };
  montre();
  return el('label', { class: 's-curseur' }, [el('span', { text: lib }), r, v]);
}
/** « Durée du bilan »: how long the closing card stays at the end of the video (3 to 30 s), counted in its length. */
function curseurBilan() {
  const v = el('b'), r = el('input', { type: 'range', min: 3, max: 30, step: 1, value: O.dureeBilan });
  const montre = () => { v.textContent = Math.round(+O.dureeBilan) + ' s'; };
  r.oninput = () => { O.dureeBilan = +r.value; garde(); montre(); }; montre();
  return el('label', { class: 's-curseur' }, [el('span', { text: T.duree_bilan }), r, v]);
}
function titreBloc(texte) { return el('div', { class: 'aide titre-bloc', text: texte }); }
function rafraichit() { if (S) { piecesAllure(); dessineCadre(); maj(); } }
/**
 * The options, the same for one pass and for several: the margins before the AOS and after the LOS, how the passes
 * follow each other, the paces, the zooms, the companions, what shows, the texts' size, the accelerated replay.
 */
function panneauOptions(p) {
  const pc = !!window.SATME_PC, seul = S.ps.length === 1;
  p.appendChild(titreBloc(T.marges));
  p.appendChild(el('div', { class: 'commandes' }, [curseurMarge('mAvant', T.marge_avant), curseurMarge('mApres', T.marge_apres)]));
  // Three paces: outside AOS → LOS (the margins, between two passes), from the AOS to the LOS, on a picture or a contact;
  // passes in a row: the pause between them.
  p.appendChild(titreBloc(T.vitesses));
  const v = el('div', { class: 'commandes' });
  const vHors = curseurVitesse('vHors', T.s_v_hors, 10, 20000), pause = curseurPause();
  const montre = () => { pause.style.display = S.mode === 'continu' ? 'none' : ''; };
  const mode = el('select', { onchange: ev => { S.mode = O.mode = ev.target.value; garde(); S.trans = 0; montre(); fenetresSession(); maj(); } },
    [['passages', T.s_mode_passages], ['continu', T.s_mode_continu]].map(c => el('option', { value: c[0], text: c[1] })));
  mode.value = S.mode;
  v.appendChild(el('label', { class: 's-curseur' }, [el('span', { text: T.s_mode }), mode])); v.appendChild(vHors); v.appendChild(pause); montre();
  v.appendChild(curseurVitesse('vPassage', T.s_v_passage, 1, 500)); v.appendChild(curseurVitesse('vImage', T.s_v_image, .5, 100));
  p.appendChild(v);
  // One pass: nothing to follow on — said rather than hidden, the editor the same.
  if (seul) p.appendChild(el('div', { class: 'aide', text: T.s_mode_seul }));
  p.appendChild(el('div', { class: 'aide', text: T.vitesses_aide }));
  // The sound, with the speeds it depends on: the recording's, sped up to ×4 (SatMe-PC's timeline), and skipping the
  // silences — quick and silent where nothing was logged nor heard, real time with the sound round the rest, its own
  // speed (« Silences ») beside it; the page and the files.
  p.appendChild(titreBloc(T.son_titre));
  const sn = el('div', { class: 'colonnes' });
  sn.appendChild(el('div', { title: T.s_son_aide }, [caseOpt('avecSon', T.avec_son, () => { piecesAllure(); if (joue) synchro(); })]));
  if (pc) sn.appendChild(el('div', { title: T.son_accelere_aide }, [caseOpt('sonAccelere', T.son_accelere, () => { if (joue) synchro(); })]));
  p.appendChild(sn);
  p.appendChild(el('div', { class: 'aide', text: T.s_son_aide }));
  if (pc) p.appendChild(el('div', { class: 'aide', text: T.son_accelere_aide }));
  const vSil = curseurVitesse('rapide', T.accel_vitesse, 2, 100, true, chargeSegments);
  const montreSil = () => { vSil.style.display = O.accelere ? '' : 'none'; };
  p.appendChild(el('div', { class: 'commandes' }, [el('div', { title: T.accelere + '. ' + T.accel_aide },
    [caseOpt('accelere', T.accelere.split(':')[0].trim(), () => { const x = g('accelere'); if (x) x.checked = O.accelere; montreSil(); piecesAllure(); if (joue) synchro(); })]), vSil]));
  montreSil();
  const a = el('div', { class: 'colonnes' });
  a.appendChild(nombreOpt('avant', T.avant, 0, 60, chargeSegments));
  a.appendChild(nombreOpt('apres', T.apres, 0, 120, chargeSegments));
  a.appendChild(caseOpt('surActivite', T.activite_opt, chargeSegments));
  p.appendChild(a);
  p.appendChild(el('div', { class: 'aide', text: T.accel_aide }));
  if (pc) { p.appendChild(el('div', { class: 'aide duree-video' })); majDuree(); }
  if (pc) {
    // On the globe: two zooms, from afar outside the passes (a long margin: the satellite seen coming), near from the AOS to the LOS.
    p.appendChild(titreBloc(T.vue_globe));
    p.appendChild(el('div', { class: 'commandes', title: T.s_zoom_aide }, [curseurZoom('zHors', T.s_zoom_hors), curseurZoom('zPassage', T.s_zoom_passage)]));
    // More satellites going round: the station's favourites (all of them when it has none).
    const favs = (FAV || []).filter(s => s.nom !== S.sat), l = favs.some(s => s.fav) ? favs.filter(s => s.fav) : favs;
    if (l.length) {
      const compte = () => T.s_autres + (O.autres.length ? ' (' + O.autres.filter(n => l.some(s => s.nom === n)).length + ')' : '');
      const d = el('details', { class: 's-autres' }, [el('summary', { text: compte() }), el('div', { class: 'aide', text: T.s_autres_aide })]);
      const cases = el('div', { class: 'colonnes' });
      l.forEach(s => {
        const k = el('input', { type: 'checkbox' }); k.checked = O.autres.includes(s.nom);
        k.onchange = () => { O.autres = O.autres.filter(n => n !== s.nom).concat(k.checked ? [s.nom] : []); garde(); compagnons(); d.firstChild.textContent = compte(); };
        cases.appendChild(el('label', {}, [k, document.createTextNode(' ' + s.nom)]));
      });
      d.appendChild(cases);
      d.appendChild(caseOpt('tachesAutres', T.s_taches, compagnons));
      p.appendChild(d);
    }
  }
  p.appendChild(titreBloc(T.afficher));
  const c = el('div', { class: 'colonnes' });
  [['sstv', T.aff_sstv, chargeSegments], ['fiches', T.aff_fiche], ['encart', T.aff_encart], ['encartCumul', T.aff_encart_cumul], ['smetre', T.aff_smetre], ['freq', T.aff_freq], ['locator', T.aff_locator, dessineCarte]]
    .concat(pc ? [['vignettes', T.s_vignettes], ['cascFt', T.aff_casc], ['ftCarte', T.aff_ftcarte, dessineCarte], ['ftLiens', T.aff_lia, dessineCarte], ['tabFt', T.aff_tabft]] : []).forEach(q => c.appendChild(caseOpt(q[0], q[1], () => { if (q[2]) q[2](); rafraichit(); })));
  p.appendChild(c);
  // The FT4/FT8 stations on the map and the globe: how they are named.
  if (pc) {
    const sm = el('select', { onchange: ev => { O.ftCarteMode = ev.target.value; garde(); dessineCarte(); rafraichit(); } },
      [['indicatif', T.ftc_ind], ['locator', T.ftc_loc], ['les-deux', T.ftc_deux]].map(c => el('option', { value: c[0], text: c[1] })));
    sm.value = O.ftCarteMode; p.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.ftc_mode }), sm]));
    p.appendChild(el('button', { type: 'button', class: 'bouton', text: T.lia_ouvrir, onclick: () => liaOuvre() }));
  }
  p.appendChild(curseurPolice(rafraichit));
  if (pc) { blocMarq(p); blocSil(p); blocFilm(p); blocSt(p); blocLogo(p); blocTextes(p); }
  // The FT8/FT4 messages over the replay, when the pass has some (or a recording to read them from).
  blocFt(p);
  blocNum(p);
  if (S.images.length) p.appendChild(el('p', { class: 'aide', text: T.sstv_cadre + ' — ' + T.sstv_cadre_aide }));
  p.appendChild(el('p', { class: 'aide', text: T.options_aide }));
}
/**
 * The files, the same for one pass and for several, made as the page plays them: the video, a GIF, the moment as a
 * picture, the sound, the pass file; the whole or the stretch chosen; the sky, the map (each pass in turn) or the globe;
 * 16:9 or a phone's 9:16; the SSTV picture and the report's panels where they were placed here.
 */
let deQuoi = 'tout';
function panneauExports(p) {
  const pc = !!window.SATME_PC, n = S.ps.length;
  const radio = (nom, val, lib, coche, sur) => { const r = el('input', { type: 'radio', name: nom, value: val }); r.checked = coche; r.addEventListener('change', sur); return el('label', {}, [r, document.createTextNode(' ' + lib)]); };
  // The stretch's times and length beside its choice, so a tiny one is seen before making it.
  const libSel = sel ? T.de_quoi_sel + ' (' + hms(sel[0]) + ' → ' + hms(sel[1]) + ', ' + duree(sel[1] - sel[0]) + ')' : T.de_quoi_sel;
  p.appendChild(el('div', { class: 'rangee' }, [radio('quoi', 'sel', libSel, deQuoi === 'sel', () => { deQuoi = 'sel'; panneau(); }),
    radio('quoi', 'tout', n > 1 ? tf('s_resume', n, S.images.length) : T.de_quoi_tout, deQuoi === 'tout', () => { deQuoi = 'tout'; panneau(); })]));
  const ti = el('input', { placeholder: n > 1 ? T.s_video_titre : T.titre_extrait, style: 'width:100%', value: S.titre || '' });
  ti.addEventListener('input', () => { S.titre = ti.value; carteSession(); });
  p.appendChild(ti);
  const c = el('div', { class: 'colonnes' });
  const res = el('select', { onchange: ev => { O.res = ev.target.value; garde(); } }, [['XS', T.res_xs], ['M', T.res_m], ['HD', T.res_hd]].map(([v, l]) => el('option', { value: v, text: l })));
  res.value = O.res;
  c.appendChild(el('label', { class: 'rangee' }, [el('span', { text: T.resolution }), res]));
  c.appendChild(el('div', { class: 'rangee' }, [el('span', { class: 'aide', text: T.vue }),
    radio('vueF', 'ciel', T.vue_ciel, O.vue === 'ciel', () => { montreVue('ciel'); panneau(); }), radio('vueF', 'carte', T.vue_carte, O.vue === 'carte', () => { montreVue('carte'); panneau(); })].concat(
    pc ? [radio('vueF', 'globe', T.vue_globe, O.vue === 'globe', () => { montreVue('globe'); panneau(); })] : [])));
  // On the PC: the file's format, its frame drawn over the replay (the phone's own files keep its 3:4).
  if (pc) c.appendChild(el('div', { class: 'rangee' }, [el('span', { class: 'aide', text: T.format }),
    radio('formatF', 'paysage', T.format_paysage, O.format !== 'telephone', () => { O.format = 'paysage'; garde(); dessineCadre(); majSstv(); majElements(); }),
    radio('formatF', 'telephone', T.format_portrait, O.format === 'telephone', () => { O.format = 'telephone'; garde(); dessineCadre(); majSstv(); majElements(); })]));
  c.appendChild(caseOpt('ouverture', T.ouverture, rafraichit)); c.appendChild(caseOpt('recap', T.recap, rafraichit));
  if (pc) c.appendChild(curseurBilan());
  // The sound and skipping the silences: in « Options » (« Son »), with the speeds; the files follow them.
  c.appendChild(caseOpt('paquetQsos', T.paquet_qsos));
  p.appendChild(c);
  p.appendChild(el('div', { class: 'rangee' }, [el('button', { class: 'primaire', text: n > 1 ? T.s_video : T.video, onclick: () => fabrique('video') }),
    el('button', { class: 'discret', text: T.gif, onclick: () => fabrique('gif') }), el('button', { class: 'discret', text: T.image, onclick: () => fabrique('image') }),
    el('button', { class: 'discret', text: T.son, onclick: () => fabrique('son') }), el('button', { class: 'discret', text: T.paquet, onclick: () => fabrique('paquet') })]
    .concat(pc ? [el('button', { class: 'discret', text: T.tabimg, title: T.lia_images, onclick: () => fabrique('tableau') })] : [])));
  // The FT4/FT8 table alone, as pictures: one tall picture or a page each, light or dark.
  if (pc) p.appendChild(el('div', { class: 'rangee' }, [caseOpt('tabUne', T.tabimg_une), caseOpt('tabClair', T.tabimg_clair)]));
  // How long the video will be: its own timeline (the preview's), before it is made.
  if (pc) { p.appendChild(el('div', { class: 'duree-video', style: 'margin:4px 0;font-weight:600' })); majDuree(); }
  if (pc) p.appendChild(el('div', { class: 'aide', text: T.exp_unique }));
  if (n > 1) p.appendChild(el('div', { class: 'aide', text: T.exp_plusieurs }));
  p.appendChild(el('div', { id: 'fabrication' }));
  // The pass shown's SSTV pictures and report panels (each pass keeps its own).
  if (n > 1) p.appendChild(titreBloc(tf('s_passage', S.i + 1, n) + ' · ' + jour(P.de)));
  p.appendChild(el('div', { id: 'blocSstv' })); dessineSstvChoix();
}
/** The editor's words for the station, the same for one pass or several. */
function optionsSession(sat) {
  const b = v => v ? '1' : '0', [ma, mp] = marges();
  return { mode: S ? S.mode : 'passages', vitesse: O.vPassage, vHors: O.vHors, vPassage: O.vPassage, vImage: O.vImage, vignettes: b(O.vignettes),
    zHors: O.zHors, zPassage: O.zPassage, autres: O.autres.filter(n => n !== sat).join(','), tachesAutres: b(O.tachesAutres), avecSon: b(O.avecSon),
    entre: O.entre, transition: O.transition, margeAvant: ma, margeApres: mp };
}
/**
 * The words of a file asked of SatMe-PC (« /fabrique-session »), [quoi] the kind — the same words ask the preview's
 * timeline (« /chronologie », [chApercu]): the margins, the paces and the page's « Vitesse » (« lecture »), the
 * accelerated replay, the view and the globe's camera (« cam »), the cards; the stretch chosen when it is the one asked.
 */
function parametresRendu(quoi) {
  const b = v => v ? '1' : '0';
  const q = Object.assign({ quoi: quoi, t: Math.round(t), ids: S.ids.join(','), titre: S.titre || '', police: O.police, utc: b(utc),
    res: O.res, format: O.format === 'telephone' ? 'telephone' : 'paysage', vue: O.vue, sstv: b(O.sstv), fiches: b(O.fiches), smetre: b(O.smetre), freq: b(O.freq),
    locator: b(O.locator), ouverture: b(O.ouverture), recap: b(O.recap), cadreSstv: texteCadre(cadreSstv), style: Orbites.styleActif(), villes: Orbites.villesActives(),
    etiquettes: Orbites.etiquettesActives(), detail: Orbites.detailActif(), accelere: b(O.accelere), rapide: O.rapide, accAvant: O.avant, accApres: O.apres,
    ftc: b(O.ftCarte), ftcMode: O.ftCarteMode, lia: b(O.ftLiens), tabFt: b(O.tabFt), tabUne: b(O.tabUne), tabClair: b(O.tabClair), surActivite: b(O.surActivite), contacts: b(O.paquetQsos), lecture: vitesse, cam: Orbites.cameraActive(), dureeBilan: O.dureeBilan, sonAccelere: b(O.sonAccelere), casc: b(O.cascFt && !!P && P.sons && P.sons.length > 0), cascX: O.cascX, cascY: O.cascY, cascL: O.cascL, cascH: O.cascH }, { intro: O.intro, introStyle: O.introStyle, introS: O.introS, introBulle: O.introBulle, introTexte: O.introTexte, outro: b(O.outro), att: b(O.att), attN: O.attN, sil: silRequete(), act: zonesRequete('n'), sup: zonesRequete('v'), autoOff: autoOff() ? '1' : '0', marq: marqRequete(), fondu: b(O.fondu), mus: b(O.mus && (musNom !== null || musFilmId() !== '')), musId: musFilmId(), musN: O.musN, musDuck: b(O.musDuck), musParole: b(O.musParole), musCredit: b(O.musCredit) }, (O.st ? { st: '1', stz: JSON.stringify(Object.assign({}, O.stz, { passe: stNbPasse() })), stDec: stDecGet(), epel: O.stEpel ? '1' : '0' } : {}), (O.logo && logoPret ? { logo: '1', logoX: O.logoX, logoY: O.logoY, logoL: O.logoL, logoO: O.logoO } : {}), (window.SATME_PC && textesUtiles().length ? { txt: JSON.stringify(textesUtiles()) } : {}), optionsSession(S.sat), Orbites.cadrage(), paramsFt());
  if (deQuoi === 'sel' && sel && quoi !== 'image' && quoi !== 'paquet') { q.de = Math.round(sel[0]); q.a = Math.round(sel[1]); }
  return q;
}
/** What the page shows, made by the station: the same engine for one pass or several (the phone's own files: [fabriqueTelephone]). */
async function fabrique(quoi) {
  if (!window.SATME_PC) return fabriqueTelephone(quoi);
  const q = parametresRendu(quoi);
  // The map as framed here, in the file's frame: its view's centre and width — for the pass it shows, the others framed to themselves.
  if (O.vue === 'carte') { const c = g('carte'), f = cadreFichier(); q.mcx = mcx; q.mcy = mcy; q.zc = zc; q.cw = c.clientWidth; q.ch = c.clientHeight; q.carteId = P.id;
    if (f) { const s = 256 * Math.pow(2, zc); q.mcx = mcx + (f.fx + f.fw / 2 - f.W / 2) / s; q.mcy = mcy + (f.fy + f.vh / 2 - f.H / 2) / s; q.cw = f.fw; q.ch = f.vh; } }
  const zone = g('fabrication'); zone.innerHTML = '';
  const barre = el('progress', { max: 100, value: 0 }), mot = el('div', { class: 'aide', text: tf('en_cours', 0) });
  zone.appendChild(mot); zone.appendChild(barre);
  const j = await lire('/fabrique-session', q).catch(() => ({ ok: false }));
  if (!j.ok) { mot.textContent = j.raison === 'ffmpeg' ? T.s_sans_ffmpeg : j.raison === 'tabvide' ? T.lia_vide : T.echec; return; }
  await suitTravail(j, zone, barre, mot);
  if (quoi === 'son' && zone.textContent === T.echec) zone.firstChild.textContent = T.s_sans_son;
}
/* Several passes' strip, the pictures as they come, the cards: drawn with each moment. */
function majSession() {
  carteSession();
  document.querySelectorAll('#panneau .mo.pa').forEach(r => r.classList.toggle('actif', +r.dataset.i === S.i));
  // The pictures as they come, in the strip under the timeline.
  const gal = g('sGalerie');
  if (gal) {
    const recues = S.images.filter(m => m.a <= t);
    gal.style.display = O.vignettes && S.images.length ? 'flex' : 'none';
    if (S.vues > recues.length) { gal.innerHTML = ''; S.vues = 0; }
    while (S.vues < recues.length) { const m = recues[S.vues++];
      gal.appendChild(el('figure', {}, [el('img', { src: url('/image', { f: m.f, id: m.pid, n: tourVersion }), alt: '', loading: 'lazy' }), el('figcaption', { text: hms(m.a) })])); gal.scrollLeft = gal.scrollWidth; }
  }
  const c = g('sFrise'); if (!c) return;
  const w = c.clientWidth, h = c.clientHeight, d = Math.min(2, devicePixelRatio || 1);
  if (c.width !== Math.round(w * d)) { c.width = Math.round(w * d); c.height = Math.round(h * d); }
  const x = c.getContext('2d'); x.setTransform(d, 0, 0, d, 0, 0); x.clearRect(0, 0, w, h);
  let x0 = 0;
  S.segs.forEach((q, i) => { const l = (q[1] - q[0]) / S.duree * w; x.fillStyle = i === S.i ? 'rgba(63,224,200,.35)' : 'rgba(154,167,180,.18)'; x.fillRect(x0 + 1, 8, Math.max(1, l - 2), h - 16); x0 += l; });
  x.fillStyle = COULHEX.SSTV; S.images.forEach(m => x.fillRect(xSession(m.a) * w - 1, 4, 3, h - 8));
  x.fillStyle = '#fff'; x.fillRect(xSession(t) * w - 1, 0, 2, h);
}

// ------------------------------------------------------------ making on the phone
// A size in the page's language: « 12,3 Mo », « 12.3 MB ».
function taille(o) { const en = document.documentElement.lang === 'en'; return (o / 1048576).toFixed(1).replace('.', en ? '.' : ',') + (en ? ' MB' : ' Mo'); }
/** The phone's own files (its journal page): its words, one pass. */
async function fabriqueTelephone(quoi) {
  const b = v => v ? '1' : '0';
  const p = { id: P.id, quoi: quoi, carte: O.vue === 'carte' ? '1' : '0', vue: O.vue, t: Math.round(t), police: O.police, utc: b(utc), res: O.res, ouverture: b(O.ouverture), recap: b(O.recap),
    avecSon: b(O.avecSon), accelere: b(O.accelere), avant: O.avant, apres: O.apres, rapide: O.rapide, surActivite: b(O.surActivite),
    sstv: b(O.sstv), fiches: b(O.fiches), smetre: b(O.smetre), freq: b(O.freq), locator: b(O.locator) };
  // The box as it is here (ticked or not), whatever the station's setting.
  if (quoi === 'paquet') p.contacts = b(O.paquetQsos);
  if (deQuoi === 'sel' && sel && quoi !== 'image' && quoi !== 'paquet') { p.de = Math.round(sel[0]); p.a = Math.round(sel[1]); p.titre = S.titre || ''; }
  // The map as framed here (centre, zoom, the width it is shown at): the export shows the same.
  if (O.vue === 'carte') { const c = g('carte'); p.mcx = mcx; p.mcy = mcy; p.zc = zc; p.cw = c.clientWidth; p.ch = c.clientHeight; }
  // The SSTV picture where it shows here (or "auto").
  p.cadreSstv = texteCadre(cadreSstv);
  const zone = g('fabrication'); zone.innerHTML = '';
  const barre = el('progress', { max: 100, value: 0 }), mot = el('div', { class: 'aide', text: tf('en_cours', 0) });
  zone.appendChild(mot); zone.appendChild(barre);
  const j = await lire('/fabrique', p); if (!j.ok) { mot.textContent = T.echec; return; }
  await suitTravail(j, zone, barre, mot);
}
/** A file being made on the station: its progress, then its link and a look at it. */
async function suitTravail(j, zone, barre, mot) {
  while (true) {
    await new Promise(r => setTimeout(r, 700));
    const e = await lire('/travail', { n: j.travail });
    barre.value = Math.round(e.progres * 100); mot.textContent = tf('en_cours', Math.round(e.progres * 100));
    if (!e.fini) continue;
    zone.innerHTML = '';
    if (!e.ok) { zone.appendChild(el('div', { class: 'aide', text: T.echec })); return; }
    const lien = url('/fichier', { n: j.travail });
    zone.appendChild(el('div', { class: 'rangee' }, [el('span', { text: tf('pret', e.nom, taille(e.taille)) }),
      el('a', { href: lien, download: e.nom }, [el('button', { class: 'primaire', text: '⤓ ' + T.telecharger })])]));
    if (/\.(png|gif)$/.test(e.nom)) zone.appendChild(el('img', { src: url('/fichier', { n: j.travail, voir: '1' }), style: 'max-width:100%;max-height:50vh;margin-top:6px;border-radius:6px' }));
    else if (/\.mp4$/.test(e.nom)) zone.appendChild(el('video', { src: url('/fichier', { n: j.travail, voir: '1' }), controls: '', style: 'max-width:100%;max-height:50vh;margin-top:6px' }));
    if (/\.mp4$/.test(e.nom)) siteVideo(zone, e.nom);
    else if (/\.wav$/.test(e.nom)) zone.appendChild(el('audio', { src: url('/fichier', { n: j.travail, voir: '1' }), controls: '', style: 'width:100%;margin-top:6px' }));
    return;
  }
}
/** SatMe-PC only: « Publier sur le site » (Réglages › Envoyer vers un site web, the module « Publication web », off by default) under a video made, when its kind is not « Jamais ». */
async function siteVideo(zone, nom) {
  if (!window.SATME_PC) return;
  let S = null; try { S = await (await fetch(base + '/api/site')).json(); } catch (x) {}
  if (!S || !S.ok || !S.configure || S.modes['journal-video'] === 'jamais') return;
  const dit = el('span', { class: 'aide' });
  const b = el('button', { text: '🌐 Envoyer vers le site' });
  b.onclick = async () => {
    let j = null;
    try { j = await (await fetch(base + '/api/site/publie', { method: 'POST', headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: 'type=journal-video&ref=' + encodeURIComponent(nom) })).json(); } catch (x) {}
    dit.textContent = j ? (j.ok ? '🌐 ' + j.message : '✗ ' + (j.erreur || '')) : '✗';
  };
  zone.appendChild(el('div', { class: 'rangee', style: 'margin-top:6px' }, [b, dit]));
}
${PageJournalFt.JS}
${PageJournalAudio.JS}
g('tPorte').textContent = T.titre; g('tCode').textContent = T.code; g('entrer').textContent = T.entrer;
g('tTitre').textContent = 'SatMe · ' + T.titre; g('tSous').textContent = T.sous; g('tChoisir').textContent = T.choisir;
g('lienPupitre').textContent = T.pupitre; g('lienPupitre').href = base + '/';
g('lienPlanche').textContent = T.planche; g('lienPlanche').href = base + '/planche';
g('entrer').onclick = entrer;
g('bNouveau').textContent = T.n_bouton; g('bNouveau').onclick = () => nouveau().catch(() => {});
// A session of several passes on the globe (SatMe-PC).
if (window.SATME_PC) { const b = el('button', { class: 'discret', text: '🌍 ' + T.session, title: T.session_aide, onclick: () => construitSession(null) }); g('bNouveau').after(b); }
g('code').addEventListener('keydown', ev => { if (ev.key === 'Enter') entrer(); });
g('filtre').onchange = ev => { filtre = ev.target.value; dessineListe(); };
if (cle) demarre().catch(() => {}); else porte();
</script>
</body>
</html>
"""
}
