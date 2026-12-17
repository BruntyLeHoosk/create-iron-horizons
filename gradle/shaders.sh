#!/usr/bin/env bash
# The shader client has its own game directory, including its mods and Iris settings.
set -euo pipefail
mkdir -p run/shaders/{mods,shaderpacks,config}
cd run/shaders
if [[ ! -e options.txt ]]; then
    printf 'version:3955\nguiScale:3\nrenderDistance:10\nsimulationDistance:5\n' > options.txt
fi

download() {
    local file=$1 version=$2 hash=$3
    if [[ ! -f $file ]]; then
        curl -fLsS --retry 3 "https://cdn.modrinth.com/data/$version/${file##*/}" -o "$file.part"
        echo "$hash  $file.part" | sha256sum --check
        mv "$file.part" "$file"
    else
        echo "$hash  $file" | sha256sum --check
    fi
}

download mods/iris-neoforge-1.8.12+mc1.21.1.jar YL57xq9U/versions/t3ruzodq \
    3e3f94d2d5cdcb8145c4385d521974aa2d8669b2cc212351f70cf06488182e83
download mods/sodium-neoforge-0.6.13+mc1.21.1.jar AANobbMI/versions/Pb3OXVqC \
    7acd7af2ef75ec883a6872c17494ead65e38025151eb08a1d60e36d34377f403
pack=ComplementaryReimagined_r5.7.1.zip
download "shaderpacks/$pack" HVnmMxH1/versions/836bPNGo \
    24a20634a7832d422d3cd5023be16829f26840e25c69404dd418306ea79f63f0
printf 'enableShaders=true\nshaderPack=%s\n' "$pack" > config/iris.properties
cat > "shaderpacks/$pack.txt" <<'OPTIONS'
SHADOW_QUALITY=1
shadowDistance=96.0
LIGHTSHAFT_QUALI_DEFINE=1
OPTIONS
