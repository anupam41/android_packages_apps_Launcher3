package com.android.launcher3.icons;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.drawable.Drawable;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

/** Reads component mappings from installed ADW-compatible appfilter icon packs. */
public final class InstalledIconPack {
    public static final String PREFERENCES = "installed_icon_pack";
    public static final String SELECTION = "package";
    private static String sState = "";
    private static Resources sResources;
    private static final Map<String, String> sIcons = new HashMap<>();

    private InstalledIconPack() {}

    public static String selected(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(SELECTION, "");
    }

    public static ArrayList<String> packages(Context context) {
        TreeSet<String> packages = new TreeSet<>();
        for (String action : new String[]{"org.adw.launcher.THEMES",
                "com.gau.go.launcherex.theme", "com.novalauncher.THEME"}) {
            context.getPackageManager().queryIntentActivities(new Intent(action), 0)
                    .forEach(info -> packages.add(info.activityInfo.packageName));
        }
        return new ArrayList<>(packages);
    }

    public static String state(Context context) {
        String pack = selected(context);
        if (pack.isEmpty()) return "";
        try {
            var info = context.getPackageManager().getPackageInfo(pack, 0);
            return pack + ":" + info.lastUpdateTime + ":" + info.getLongVersionCode();
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    public static synchronized Drawable icon(Context context, PackageItemInfo item, int density) {
        String state = state(context);
        if (!state.equals(sState)) {
            sState = state;
            sIcons.clear();
            sResources = null;
            if (!state.isEmpty()) load(context, selected(context));
        }
        if (sResources == null || item.name == null) return null;
        ComponentName component = new ComponentName(item.packageName, item.name);
        String drawable = sIcons.get(component.flattenToString());
        if (drawable == null) return null;
        try {
            int id = sResources.getIdentifier(drawable, "drawable", selected(context));
            return id == 0 ? null : sResources.getDrawableForDensity(id, density, null);
        } catch (Resources.NotFoundException e) {
            return null;
        }
    }

    private static void load(Context context, String pack) {
        try {
            Resources resources = context.getPackageManager().getResourcesForApplication(pack);
            int id = resources.getIdentifier("appfilter", "xml", pack);
            if (id != 0) {
                try (XmlResourceParser parser = resources.getXml(id)) {
                    parse(parser);
                }
            } else {
                try (InputStream stream = resources.getAssets().open("appfilter.xml")) {
                    XmlPullParser parser = Xml.newPullParser();
                    parser.setInput(stream, "UTF-8");
                    parse(parser);
                }
            }
            sResources = resources;
        } catch (Exception e) {
            sIcons.clear();
            sResources = null;
        }
    }

    private static void parse(XmlPullParser parser) throws Exception {
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.getEventType() != XmlPullParser.START_TAG
                    || !"item".equals(parser.getName())) continue;
            String component = parser.getAttributeValue(null, "component");
            String drawable = parser.getAttributeValue(null, "drawable");
            if (component == null || drawable == null) continue;
            if (component.startsWith("ComponentInfo{") && component.endsWith("}")) {
                component = component.substring(14, component.length() - 1);
            }
            ComponentName name = ComponentName.unflattenFromString(component);
            if (name != null) sIcons.put(name.flattenToString(), drawable);
        }
    }
}
