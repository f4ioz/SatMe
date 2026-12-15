/*
 * SatMe — amateur radio satellite tracking
 * Copyright (C) 2025-2026  Olivier Gouyen (F4IOZ)
 * SPDX-License-Identifier: GPL-2.0-or-later
 *
 * Free software under the GNU GPL, version 2 or later. Without any warranty.
 * The full licence text is in the LICENSE file.
 */
package fr.f4ioz.satcombo.demo

/**
 * The phone layer of SatMe-PC's page: media queries only, appended last in the `<style>` so that it wins over the
 * desktop rules at equal weight. Goal: the page is never wider than the screen (no sideways scroll), touch targets are
 * big enough and the STOP buttons stay on screen. Nothing here applies above 760 px.
 *
 * Plain constants: no Kotlin template.
 */
object TelephonePagePc {

    val CSS = """
  /* Never wider than the screen: grid and flex items may shrink, wide things scroll inside their own box. */
  @media (max-width:760px) {
    html, body { max-width:100%; overflow-x:hidden; }
    /* !important: Locators, Avions, Navires and Espace set their two columns inline; without it the second one sat off the screen, cut off. */
    .grille2 { grid-template-columns:minmax(0,1fr) !important; padding:8px; }
    .grille2 > *, .grille3c > *, .tq-grille > *, .reg > *, .mt-cadre, .mt-zone, .sx > * { min-width:0; max-width:100%; }
    .grille2 > .carte, .grille2 > div { overflow-x:auto; }
    .reg-corps { max-width:100%; overflow-x:auto; }
    .reg-corps .carte, .reg-corps .ligne { min-width:0; max-width:100%; }
    #v-qo100 .tq-chute > .t { flex-wrap:wrap !important; }
    .mt-puces, .mt-puce.tient { white-space:normal; max-width:100%; }
    .mt-zone { justify-content:flex-start; }
    .av-table { display:block; max-width:100%; overflow-x:auto; }
    #ason-offre { bottom:66px; right:8px; max-width:calc(100vw - 16px); }
  }
  /* Touch targets: at least about 36 px high for what a finger has to hit. */
  @media (max-width:760px) {
    :where(.vue, #v-reglages, #tete, dialog, .txf) :where(button, select, input:not([type=checkbox]):not([type=radio]):not([type=range]):not([type=color]), summary) { min-height:36px; }
    :where(.vue, #v-reglages, dialog) :where(input[type=checkbox], input[type=radio]) { width:20px; height:20px; }
    #tete button, #tete a, .vue button.q, .vue .pli-b, .vue button.discret { min-width:32px; }
    .txf-stop, .cwq-stop, .cwp-stop, .f8son-stop, .emep-stop, .fe-stop { min-height:44px; }
  }
"""
}
