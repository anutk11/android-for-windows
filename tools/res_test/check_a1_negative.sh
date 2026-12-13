#!/usr/bin/env bash
# Rule 4: run the same positive regression suite with precisely one older
# production class at a time. All other classes and JVM adapters stay current.
set -euo pipefail
android_jar=${1:?android.jar path required}
pre_visual=e6579e6cdf10c090df9185a7433f40b54985813a
pre_policy=48959e3fcb20de8d9e0c5369be454629c2593b38
for revision in "$pre_visual" "$pre_policy"; do
    if ! git cat-file -e "$revision^{commit}" 2>/dev/null; then
        git fetch --no-tags --depth=1 origin "$revision"
    fi
    test "$(git rev-parse "$revision^{commit}")" = "$revision"
done
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
base_cp="out/res_test_cls:out/res_stubs_cls:out/fw_cls:$android_jar"
negative() {
    local name=$1 revision=$2 source=$3 expected=$4
    local dir="$tmp/$name"
    mkdir -p "$dir/src" "$dir/classes"
    git show "$revision:$source" > "$dir/src/${source##*/}"
    javac --release 8 -Xlint:-options -cp "out/fw_cls:$android_jar:out/res_stubs_cls" -d "$dir/classes" "$dir/src/${source##*/}"
    local rc=0
    java -cp "$dir/classes:$base_cp" ResourcePipelineTest > "$dir/result.log" 2>&1 || rc=$?
    if [ "$rc" -ne 1 ] || ! grep -Fq "java.lang.AssertionError: A1: $expected" "$dir/result.log"; then
        cat "$dir/result.log"
        echo "A1 negative $name did not fail for the required reason (exit=$rc)" >&2
        return 1
    fi
    echo "A1_NEGATIVE_${name}_PASS: $expected"
}
negative TEXT "$pre_visual" framework/java/android/widget/TextView.java "setTextColor schedules redraw"
negative IMAGE "$pre_visual" framework/java/android/widget/ImageView.java "setImageBitmap schedules layout"
negative VIEW "$pre_visual" framework/java/android/view/View.java "setAlpha schedules redraw"
negative POLICY "$pre_policy" framework/java/com/afw/AfwLauncher.java "clean unchanged root must not render"
