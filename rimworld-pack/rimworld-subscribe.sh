#!/usr/bin/env bash
# RimWorld baller subscribe walker.
# Opens Steam Workshop pages one at a time so you can hit Subscribe in the Steam client.
# Reference: rimworld-baller.md

set -u

open_workshop() {
    local id="$1"
    local label="$2"
    local i="$3"
    local n="$4"
    printf "\n[%d/%d] %s (id=%s)\n" "$i" "$n" "$label" "$id"
    open "steam://url/CommunityFilePage/$id"
    printf "   → Subscribe in Steam, then press [Enter] for next, [s] to skip, [q] to quit: "
    read -r reply
    case "$reply" in
        q|Q) echo "quit."; exit 0 ;;
        s|S) echo "   skipped." ;;
    esac
}

# === BULK COLLECTIONS (do these first — one click subscribes to dozens) ===
COLLECTIONS=(
    "1884025115|Vanilla Expanded (Oskar Potocki) — bulk Tier 3"
    "3526522907|Essential QoL — bulk Tier 2"
    "3655839737|Current 1.6 performance mods — bulk Tier 1"
)

# === INDIVIDUAL MODS (mods not covered by the collections, or critical to verify) ===
# Tier 0 foundations
MODS=(
    "2009463077|Harmony"
    "2934420700|Prepatcher"
    "2876387993|Fishery"
    "818773962|HugsLib"
    "2023507013|Vanilla Expanded Framework"
    "839005762|Humanoid Alien Races"

    # Tier 1 perf gap-fillers
    "3357374652|Performance Fish"
    "3481793834|Adaptive TPS"
    "1561387055|Graphics Settings+"
    "2733839845|Better Loading"

    # Tier 2 QoL essentials not in Essential QoL collection
    "761421485|Allow Tool"
    "1279012058|Pick Up And Haul"
    "1561769193|Common Sense"
    "1508849350|RimHUD"
    "730936602|Achtung!"
    "3550360467|Defensive Positions - Forked"
    "1414302925|Numbers"
    "1504723424|Smart Speed"
    "1372003680|Replace Stuff"
    "2120993965|While You're Up"
    "3512466087|QualityBuilder Unofficial 1.6"
    "2800857642|Map Preview"
    "2278449977|Colony Manager"
    "3496551856|Cleaning Area Relaunched"
    "1446523594|Dubs Mint Menus"
    "2826922787|Dubs Mint Minimap"
    "1505914869|Better ModMismatch Window"
    "2006605356|CM Color Coded Mood Bar"
    "1319782555|Snap Out!"
    "2031734067|Compact Hediffs"
    "1677616980|Bionic icons"
    "1235181370|Designator Shapes"
    "1874644848|Character Editor"
    "872762753|MinifyEverything"
    "2016331497|Damage Indicators"
    "2896207870|Death Rattle Continued"
    "935982361|Better Workbench Management"
    "2202185773|Smarter Construction"
    "1195427067|Architect Icons"

    # Tier 4 Alpha series
    "1541721856|Alpha Animals"
    "1841354677|Alpha Biomes"
    "2891845502|Alpha Genes"
    "2661356814|Alpha Memes"
    "2973169158|Alpha Mechs"
    "3403180654|Alpha Books"
    "3275091331|Alpha Implants"
    "3382446150|Alpha Crafts"
    "3070780021|Alpha Prefabs"
    "3448953006|Alpha Skills"

    # Tier 5 big content
    "2553090571|Medieval Overhaul"
    "753498552|Hospitality"
    "1557649165|Rim of Madness - Bones"
    "1201382956|RimWorld of Magic"
    "2559522384|Children, School and Learning - Continued"
    "724602224|Misc. Robots"
    "3017228040|Android Tiers Reforged"
    "1617282896|LWM's Deep Storage"
    "836308268|Dub's Bad Hygiene"
    "2034742986|Realistic Rooms Rewritten"

    # Tier 6 biomes & visuals
    "2038001322|Biomes! Core"
    "2289489078|Biomes! Caverns"
    "2773099263|Geological Landforms"
    "1542399915|Map Designer"
    "1786145673|Nature is Beautiful"
    "867467808|Camera+"
    "3158997430|Ambient Rim"
    "2362717537|Vanilla Textures Expanded"
    "2278282044|Show Hair With Hats"
)

echo "==============================================="
echo " RimWorld Baller Subscribe Walker"
echo "==============================================="
echo "Phase 1: bulk collections (3 click-throughs subscribe ~120 mods)"
echo "Phase 2: individual mods (~65 more)"
echo

read -p "Steam open and logged in? Press Enter to start, q to quit: " ready
[[ "$ready" =~ ^[qQ]$ ]] && { echo "quit."; exit 0; }

echo
echo "--- PHASE 1: BULK COLLECTIONS ---"
echo "On each collection page, click 'Subscribe to all' (top-right area)."
n=${#COLLECTIONS[@]}
i=0
for entry in "${COLLECTIONS[@]}"; do
    i=$((i+1))
    id="${entry%%|*}"
    label="${entry#*|}"
    open_workshop "$id" "$label" "$i" "$n"
done

echo
echo "--- PHASE 2: INDIVIDUAL MODS ---"
n=${#MODS[@]}
i=0
for entry in "${MODS[@]}"; do
    i=$((i+1))
    id="${entry%%|*}"
    label="${entry#*|}"
    open_workshop "$id" "$label" "$i" "$n"
done

echo
echo "DONE. Now:"
echo "  1. Wait for Steam to finish downloading (check Downloads tab)."
echo "  2. Open /Applications/RimSort.app"
echo "  3. In RimSort: click 'Sort' to auto-order, then 'Save' the load order."
echo "  4. Launch RimWorld."
