package com.android.launcher3.icons;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageItemInfo;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.util.Xml;

import org.xmlpull.v1.XmlPullParser;

import java.io.InputStream;
import java.time.LocalDate;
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
    private static final ArrayList<String> sBackgrounds = new ArrayList<>();
    private static String sMask;
    private static String sOverlay;
    private static float sScale = 1f;
    private static final Map<String, String> sCalendars = new HashMap<>();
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
        refresh(context);
        if (sResources == null || item.name == null) return null;
        ComponentName component = new ComponentName(item.packageName, item.name);
        String key = component.flattenToString();
        String prefix = sCalendars.get(key);
        if (prefix != null) {
            Drawable calendar = drawable(context, prefix + LocalDate.now().getDayOfMonth(), density);
            if (calendar != null) return calendar;
        }
        return drawable(context, sIcons.get(key), density);
    }

    public static synchronized String cacheState(Context context, String packageName) {
        refresh(context);
        for (String component : sCalendars.keySet()) {
            if (component.startsWith(packageName + "/")) {
                return sState + ":" + LocalDate.now();
            }
        }
        return sState;
    }

    public static synchronized boolean hasCalendars(Context context) {
        refresh(context);
        return !sCalendars.isEmpty();
    }

    private static void refresh(Context context) {
        String state = state(context);
        if (!state.equals(sState)) {
            sState = state;
            sIcons.clear();
            sCalendars.clear();
            sBackgrounds.clear();
            sMask = null;
            sOverlay = null;
            sScale = 1f;
            sResources = null;
            if (!state.isEmpty()) load(context, selected(context));
        }
    }

    private static Drawable drawable(Context context, String name, int density) {
        if (sResources == null || name == null) return null;
        try {
            int id = sResources.getIdentifier(name, "drawable", selected(context));
            return id == 0 ? null : sResources.getDrawableForDensity(id, density, null);
        } catch (Resources.NotFoundException e) {
            return null;
        }
    }

    /** Applies ADW fallback decorations to an unmapped app icon. */
    public static synchronized Drawable decorate(
            Context context, String packageName, Drawable original, int density) {
        refresh(context);
        if (sResources == null) return original;
        String backgroundName = sBackgrounds.isEmpty() ? null
                : sBackgrounds.get(Math.floorMod(packageName.hashCode(), sBackgrounds.size()));
        Drawable background = drawable(context, backgroundName, density);
        Drawable mask = drawable(context, sMask, density);
        Drawable overlay = drawable(context, sOverlay, density);
        if (background == null && mask == null && overlay == null && sScale == 1f) {
            return original;
        }
        int size = Math.max(1, Math.min(1024, Math.round(
                48f * (density > 0 ? density : context.getResources()
                        .getDisplayMetrics().densityDpi) / 160f)));
        Bitmap output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(output);
        draw(canvas, background, 0, size);
        int layer = canvas.saveLayer(0, 0, size, size, null);
        int inset = Math.round(size * (1f - sScale) / 2f);
        draw(canvas, original, inset, size);
        if (mask != null) {
            Paint erase = new Paint(Paint.ANTI_ALIAS_FLAG);
            erase.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
            int maskLayer = canvas.saveLayer(0, 0, size, size, erase);
            draw(canvas, mask, 0, size);
            canvas.restoreToCount(maskLayer);
        }
        canvas.restoreToCount(layer);
        draw(canvas, overlay, 0, size);
        return new BitmapDrawable(context.getResources(), output);
    }

    private static void draw(Canvas canvas, Drawable drawable, int inset, int size) {
        if (drawable == null) return;
        Rect bounds = new Rect(drawable.getBounds());
        try {
            drawable.setBounds(inset, inset, size - inset, size - inset);
            drawable.draw(canvas);
        } finally {
            drawable.setBounds(bounds);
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
            sCalendars.clear();
            sBackgrounds.clear();
            sMask = null;
            sOverlay = null;
            sScale = 1f;
            sResources = null;
        }
    }

    private static void parse(XmlPullParser parser) throws Exception {
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.getEventType() != XmlPullParser.START_TAG) continue;
            switch (parser.getName()) {
                case "iconback":
                    for (int i = 0; i < parser.getAttributeCount(); i++) {
                        if (parser.getAttributeName(i).startsWith("img")) {
                            sBackgrounds.add(parser.getAttributeValue(i));
                        }
                    }
                    continue;
                case "iconmask":
                    sMask = parser.getAttributeValue(null, "img1");
                    continue;
                case "iconupon":
                    sOverlay = parser.getAttributeValue(null, "img1");
                    continue;
                case "scale":
                    try {
                        float scale = Float.parseFloat(parser.getAttributeValue(null, "factor"));
                        if (Float.isFinite(scale) && scale > 0f && scale <= 1f) sScale = scale;
                    } catch (NumberFormatException | NullPointerException e) {
                        // Retain the default size if this pack has an invalid scale.
                    }
                    continue;
                case "item":
                case "calendar":
                    break;
                default:
                    continue;
            }
            String component = parser.getAttributeValue(null, "component");
            boolean calendar = "calendar".equals(parser.getName());
            String drawable = parser.getAttributeValue(null, calendar ? "prefix" : "drawable");
            if (component == null || drawable == null || drawable.isEmpty()) continue;
            if (component.startsWith("ComponentInfo{") && component.endsWith("}")) {
                component = component.substring(14, component.length() - 1);
            }
            ComponentName name = ComponentName.unflattenFromString(component);
            if (name != null) {
                Map<String, String> icons = calendar ? sCalendars : sIcons;
                icons.put(name.flattenToString(), drawable);
            }
        }
    }
}
