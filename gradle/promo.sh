#!/usr/bin/env bash
# Run from the project root. Keep the train test world for the next shoot.
#   bash gradle/promo.sh          screenshots of docs/promo.txt into run/shaders/screenshots
#   bash gradle/promo.sh film     films docs/film.txt into run/shaders/film, then cuts the video
#   bash gradle/promo.sh cut      cuts the video again from the shots filmed last
set -euo pipefail
export GRADLE_OPTS="${GRADLE_OPTS:-} -Dorg.gradle.daemon.idletimeout=120000"
mode=${1:-shots}
seed=-3239557746092917663
dir=run/traintest
film=run/shaders/film
# the shot the teaser on the README is taken from, its start and its length in seconds
teaser=viaduct teaser_start=1 teaser_length=7

wait_for_memory() {
    while (( $(LC_ALL=C free -g | awk '/^Mem:/{print $7}') < 9 )); do
        echo 'Waiting for 9 GiB of available memory...'
        sleep 60
    done
}

# shoot <what the log says when the client is done> <arguments of runTour>
shoot() {
    local done=$1 log=run/shaders/logs/latest.log
    shift
    mkdir -p "$dir"
    if [[ ! -e $dir/server.properties && ! -e $dir/world ]]; then
        printf 'level-seed=%s\n' "$seed" > "$dir/server.properties"
    fi
    if ! grep -Fxq "level-seed=$seed" "$dir/server.properties"; then
        echo "The promo tour needs seed $seed. Move $dir aside to keep the current world." >&2
        exit 1
    fi
    if [[ ! -f $dir/world/level.dat || ! -f $dir/railgen-traintest/tour.txt ]]; then
        wait_for_memory
        ./gradlew runTraintest -Pport=25630
    fi
    wait_for_memory
    ALSOFT_DRIVERS=null gamescope --backend headless -W 1920 -H 1080 -w 1920 -h 1080 -- \
        ./gradlew runTour -Pshaders -PtourWorld="$dir/world" "$@"
    if ! grep -Fq 'Using shaderpack: ComplementaryReimagined' "$log" || ! grep -Fq "$done" "$log"; then
        echo "The shader client did not finish with Complementary enabled. Check $log." >&2
        exit 1
    fi
}

calc() {
    awk "BEGIN { print $* }"
}

seconds() {
    ffprobe -v error -show_entries format=duration -of csv=p=0 "$1"
}

# The shots one after another with short dissolves, the title over the first and the name of the release at the end.
cut() {
    local fade=0.6 font version
    font=$(fc-match -f '%{file}' 'sans:bold')
    version=${VERSION:-$(sed -n "s/^mod_version=//p" gradle.properties)}
    local clips=("$film"/[0-9]*.mp4)
    if (( ${#clips[@]} < 2 )); then
        echo "No shots in $film; film them first." >&2
        exit 1
    fi
    local inputs=() graph='' last='[0:v]' offset=0 i
    for i in "${!clips[@]}"; do
        inputs+=(-i "${clips[$i]}")
        (( i == 0 )) && continue
        offset=$(calc "$offset + $(seconds "${clips[$((i - 1))]}") - $fade")
        graph+="$last[$i:v]xfade=transition=fade:duration=$fade:offset=$offset[v$i];"
        last="[v$i]"
    done
    local total
    total=$(calc "$offset + $(seconds "${clips[-1]}")")
    local text="fontfile=$font:fontcolor=white:shadowcolor=black@0.7:shadowx=4:shadowy=4:x=(w-text_w)/2"
    local title="if(lt(t,0.8),0,if(lt(t,1.6),t-0.8,if(lt(t,4.4),0.8,if(lt(t,5.2),5.2-t,0))))/0.8"
    local end="if(lt(t,$total-4),0,if(lt(t,$total-3.2),(t-$total+4)/0.8,1))"
    graph+="${last}drawtext=$text:fontsize=110:y=h*0.36:text='Create\: Iron Horizons':alpha='$title',"
    graph+="drawtext=$text:fontsize=46:y=h*0.36+165:text='for Create 6 on NeoForge 1.21.1':alpha='$title',"
    graph+="fade=t=in:d=0.8,fade=t=out:st=$(calc "$total - 1"):d=1,"
    graph+="drawtext=$text:fontsize=96:y=h*0.38:text='Create\: Iron Horizons $version':alpha='$end',"
    graph+="drawtext=$text:fontsize=40:y=h*0.38+150:text='github.com/BruntyLeHoosk/create-railgen':alpha='$end'[out]"
    # about 19 MB in all
    local rate
    rate=$(calc "int(19 * 8192 / $total)")
    local out="$film/iron-horizons-$version-promo.mp4"
    for pass in 1 2; do
        ffmpeg -y -loglevel error "${inputs[@]}" -filter_complex "$graph" -map '[out]' -an -c:v libx264 \
            -preset slow -b:v "${rate}k" -pass "$pass" -passlogfile "$film/x264" -pix_fmt yuv420p \
            -movflags +faststart -f mp4 "$([[ $pass == 1 ]] && echo /dev/null || echo "$out")"
    done
    stat -c '%s bytes, %n' "$out"
    local source=("$film"/[0-9]*-"$teaser".mp4)
    ffmpeg -y -loglevel error -ss "$teaser_start" -t "$teaser_length" -i "${source[0]}" \
        -vf 'fps=15,scale=640:-2:flags=lanczos' -c:v libwebp_anim -quality 60 -compression_level 6 -loop 0 -an \
        docs/images/teaser.webp
    stat -c '%s bytes, %n' docs/images/teaser.webp
}

case $mode in
    shots) shoot 'DevTour: done,' -PtourFile=docs/promo.txt ;;
    film)
        rm -rf "$film"
        shoot 'PromoFilm: done,' -Pfilm=docs/film.txt
        cut
        ;;
    cut) cut ;;
    *)
        echo "Unknown mode $mode: shots, film or cut." >&2
        exit 1
        ;;
esac
