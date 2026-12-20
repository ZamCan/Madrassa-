package com.zamcan.madrassa.quran;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import com.zamcan.madrassa.R;
import java.io.File;
import java.util.Locale;

/** Stable directory names also isolate downloads and prevent speaker misattribution. */
enum Reciter {
    ALAFASY("Mishary Rashid Alafasy", "مشاري راشد العفاسي", "Alafasy_128kbps"),
    HUSARY("Mahmoud Khalil Al-Husary", "محمود خليل الحصري", "Husary_128kbps"),
    MUALLIM("Al-Husary · Muallim", "الحصري · المصحف المعلم", "Husary_Muallim_128kbps"),
    MINSHAWI("Muhammad Siddiq Al-Minshawi", "محمد صديق المنشاوي", "Minshawy_Murattal_128kbps"),
    LOCAL("", "", "");

    private final String latin, arabic, folder;
    Reciter(String name,String ar,String folder) { latin=name; arabic=ar; this.folder=folder; }
    String label(Context c) {
        if (this == LOCAL) return c.getString(R.string.voice_local);
        return "ar".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage()) ? arabic : latin;
    }
    String url(String file) {
        if (this == LOCAL || !file.matches("[0-9]{6}\\.mp3")) throw new IllegalArgumentException();
        return "https://everyayah.com/data/" + folder + "/" + file;
    }
    File local(Context c, String name) {
        File base = new File(c.getFilesDir(), "quran_audio");
        return new File(this == ALAFASY || name.contains("-") ? base : new File(base,folder.isEmpty()?"local":folder),name);
    }
    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("reader_voice",0); }
    static Reciter current(Context c) {
        try { return valueOf(prefs(c).getString("speaker", ALAFASY.name())); }
        catch (IllegalArgumentException invalid) { return ALAFASY; }
    }
    static void choose(Activity a,Runnable changed) {
        Reciter[] choices=values();
        String[] labels=new String[choices.length];
        for(int i=0;i<choices.length;i++) labels[i]=choices[i].label(a);
        new AlertDialog.Builder(a).setTitle(R.string.voice_pick)
            .setSingleChoiceItems(labels,current(a).ordinal(),(dialog,i)->{
                QuranPlaybackService.stop(a);
                prefs(a).edit().putString("speaker",choices[i].name()).apply();
                dialog.dismiss();
                changed.run();
            }).setNegativeButton(R.string.dialog_cancel,null).show();
    }
    static boolean online(Context c) { return prefs(c).getBoolean("stream",false); }
    static void allow(Activity a,Runnable ready) {
        new AlertDialog.Builder(a).setTitle(R.string.voice_pick).setMessage(R.string.voice_network)
            .setPositiveButton(R.string.dialog_ok,(d,w)->{
                prefs(a).edit().putBoolean("stream",true).apply();
                ready.run();
            }).setNegativeButton(R.string.dialog_cancel,null).show();
    }
    boolean available(Context c,String file) {
        if(this==LOCAL) return c.getSharedPreferences("quran_audio_links",0).contains(file);
        if(local(c,file).isFile()) return true;
        if(this==ALAFASY) try(java.io.InputStream in=c.getAssets().open("solo/audio/"+file)){ return true; }
        catch(java.io.IOException ignored){}
        return false;
    }
}
