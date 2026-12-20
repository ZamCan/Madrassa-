package com.zamcan.madrassa.quran;

import android.content.Context;
import java.io.*;
import java.util.HashSet;
import com.zamcan.madrassa.domain.quran.QuranAssetIntegrity;

/** Assets are immutable during an app process. Verify once before display. */
public final class Pack {
    private static final HashSet<String> checked = new HashSet<>();
    private Pack(){}
    public static synchronized String verify(Context c,String path) throws IOException {
        String expected=hashes(c).optString(path);
        if(expected.isEmpty()) throw new FileNotFoundException(path);
        if(checked.contains(path)) return expected;
        try(InputStream in=c.getAssets().open(path)){QuranAssetIntegrity.verify(in,expected);}
        checked.add(path);
        return expected;
    }
    private static org.json.JSONObject manifest;
    private static org.json.JSONObject hashes(Context c)throws IOException{
        if(manifest==null)try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getAssets().open("pack.json"),"UTF-8"))){
            StringBuilder text=new StringBuilder();
            String line;
            while((line=reader.readLine())!=null)text.append(line);
            manifest=new org.json.JSONObject(text.toString());
        }catch(org.json.JSONException invalid){throw new IOException(invalid);}
        return manifest;
    }
}
