#!/bin/bash
# Animasi lirik widget. Lama dan jarak gerak di widget tidak bisa diatur dari kode, jadi dibuat satu berkas per ukuran.
# Angkanya harus sama dengan SAPU dan GESER di MusicWidget.java.
set -e
D="$1"; rm -rf "$D"; mkdir -p "$D/anim" "$D/layout"; N='xmlns:android="http://schemas.android.com/apk/res/android"'
BOX='android:layout_width="wrap_content" android:layout_height="wrap_content"'
IMG="$BOX android:scaleType=\"fitStart\" android:adjustViewBounds=\"true\""
# Sapuan: bingkai masuk dari kiri sementara isinya ditahan di tempat, jadi teks terang terbuka dari kiri ke kanan.
for t in 200 250 310 390 480 600 750 930 1160 1450 1800 2250 2800 3500 4400 5500 7000; do
  for q in "a -100%" "b 100%"; do set -- $q
    echo "<translate $N android:fromXDelta=\"$2\" android:toXDelta=\"0\" android:duration=\"$t\" android:interpolator=\"@android:anim/linear_interpolator\"/>" > "$D/anim/sapu_$1_$t.xml"
    echo "<layoutAnimation $N android:delay=\"0\" android:animation=\"@anim/sapu_$1_$t\"/>" > "$D/anim/sapu_l$1_$t.xml"
  done
  echo "<FrameLayout $N $BOX android:layout_marginTop=\"4dp\" android:layout_marginBottom=\"4dp\"><ImageView android:id=\"@+id/m_now\" $IMG/><FrameLayout android:id=\"@+id/m_pos\" $BOX><FrameLayout $BOX android:layoutAnimation=\"@anim/sapu_la_$t\"><FrameLayout $BOX android:layoutAnimation=\"@anim/sapu_lb_$t\"><ImageView android:id=\"@+id/m_over\" $IMG/></FrameLayout></FrameLayout></FrameLayout></FrameLayout>" > "$D/layout/sapu_$t.xml"
done
# Geser: semua baris naik dari letak lamanya saat pindah baris.
for y in 0 20 26 32 38 44 50 56 62 68 74 80 86 92 98 104 110 116; do
  A=""; if [ $y -gt 0 ]; then
    echo "<translate $N android:fromYDelta=\"${y}dp\" android:toYDelta=\"0\" android:duration=\"360\" android:interpolator=\"@android:interpolator/decelerate_cubic\"/>" > "$D/anim/geser_$y.xml"
    echo "<layoutAnimation $N android:delay=\"0\" android:animation=\"@anim/geser_$y\"/>" > "$D/anim/geser_l_$y.xml"; A="android:layoutAnimation=\"@anim/geser_l_$y\""
  fi
  echo "<FrameLayout $N android:layout_width=\"match_parent\" android:layout_height=\"match_parent\" $A><LinearLayout android:id=\"@+id/m_list\" android:layout_width=\"match_parent\" android:layout_height=\"wrap_content\" android:layout_gravity=\"center_vertical\" android:orientation=\"vertical\"/></FrameLayout>" > "$D/layout/geser_$y.xml"
done
