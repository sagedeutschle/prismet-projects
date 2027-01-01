#!/usr/bin/env bash
# Subscribe only to mods NOT yet in the workshop content folder.
# Skips anything already downloaded. Fast click-through.

set -u

WORKSHOP_DIR="$HOME/Library/Application Support/Steam/steamapps/workshop/content/294100"

# All baller IDs (Tier 0 + 1 + 2 + 4 + 5 + 6). SOS2 excluded.
MODS=(
    # Tier 0 foundations
    "2934420700|Prepatcher"
    "2876387993|Fishery"
    "839005762|Humanoid Alien Races"

    # Tier 1 perf
    "3357374652|Performance Fish"
    "3524116050|Performance - Slower Pawn Tick Rate"
    "2038874626|Dubs Performance Analyzer"
    "3481793834|Adaptive TPS"
    "1561387055|Graphics Settings+"
    "2733839845|Better Loading"

    # Tier 2 QoL essentials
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
    "3158997430|Ambient Rim"
    "2362717537|Vanilla Textures Expanded"
    "2278282044|Show Hair With Hats"
)

# Filter: keep only the missing ones.
MISSING=()
for entry in "${MODS[@]}"; do
    id="${entry%%|*}"
    if [ ! -d "$WORKSHOP_DIR/$id" ]; then
        MISSING+=("$entry")
    fi
done

n=${#MISSING[@]}
echo "==============================================="
echo " Subscribe walker: $n missing mods to subscribe"
echo "==============================================="
echo "Steam will open one page at a time. Hit Subscribe, then [Enter]."
echo "  [s]=skip, [q]=quit, [b<N>]=batch open next N pages at once"
echo

if [ "$n" -eq 0 ]; then
    echo "Nothing missing. You're done."
    exit 0
fi

i=0
for entry in "${MISSING[@]}"; do
    i=$((i+1))
    id="${entry%%|*}"
    label="${entry#*|}"
    printf "\n[%d/%d] %s (id=%s)\n" "$i" "$n" "$label" "$id"
    open "steam://url/CommunityFilePage/$id"
    printf "   → Enter=next, s=skip, q=quit: "
    read -r reply
    case "$reply" in
        q|Q) echo "quit."; exit 0 ;;
        s|S) echo "   skipped." ;;
    esac
done

echo
echo "All missing mods walked. Workshop should now be downloading."
echo "Next: switch to RimSort, click 'Refresh', then 'Sort'."
