#!/usr/bin/env bash
# Run from the project root. Keep the train test world for the next shoot.
set -euo pipefail
export GRADLE_OPTS="${GRADLE_OPTS:-} -Dorg.gradle.daemon.idletimeout=120000"
seed=-3239557746092917663
dir=run/traintest
mkdir -p "$dir"
if [[ ! -e $dir/server.properties && ! -e $dir/world ]]; then
    printf 'level-seed=%s\n' "$seed" > "$dir/server.properties"
fi
if ! grep -Fxq "level-seed=$seed" "$dir/server.properties"; then
    echo "The promo tour needs seed $seed. Move $dir aside to keep the current world." >&2
    exit 1
fi

wait_for_memory() {
    while (( $(LC_ALL=C free -g | awk '/^Mem:/{print $7}') < 9 )); do
        echo 'Waiting for 9 GiB of available memory...'
        sleep 60
    done
}

if [[ ! -f $dir/world/level.dat || ! -f $dir/railgen-traintest/tour.txt ]]; then
    wait_for_memory
    ./gradlew runTraintest -Pport=25630
fi
wait_for_memory
ALSOFT_DRIVERS=null gamescope --backend headless -W 1920 -H 1080 -w 1920 -h 1080 -- \
    ./gradlew runTour -Pshaders -PtourWorld="$dir/world" -PtourFile=docs/promo.txt

log=run/shaders/logs/latest.log
if ! grep -Fq 'Using shaderpack: ComplementaryReimagined' "$log" || ! grep -Fq 'DevTour: done,' "$log"; then
    echo "The shader tour did not finish with Complementary enabled. Check $log." >&2
    exit 1
fi
