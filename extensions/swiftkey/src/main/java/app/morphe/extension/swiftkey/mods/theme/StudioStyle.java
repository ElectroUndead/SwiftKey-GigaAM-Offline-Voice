package app.morphe.extension.swiftkey.mods.theme;

import org.json.JSONObject;
import java.util.Iterator;

final class StudioStyle {
    final JSONObject root, layout, keys, palette, assets, styles, icons;
    StudioStyle(JSONObject root) {
        this.root = root;
        layout = child(root, "primary_layout");
        keys = child(layout, "keyboard_keys");
        palette = child(root, "palette");
        assets = child(root, "assets");
        styles = child(root, "text_styles");
        icons = child(root, "icons");
    }

    static JSONObject child(JSONObject parent, String name) {
        JSONObject value = parent.optJSONObject(name);
        return value == null ? new JSONObject() : value;
    }

    JSONObject background(String type, boolean pressed) {
        JSONObject states = child(child(keys, type), "background");
        if (states.length() == 0 && !type.equals("base"))
            return background(type.equals("function") ? "base" : "function", pressed);
        return child(states, pressed && states.has("pressed") ? "pressed" : "unpressed");
    }

    JSONObject padding(String type) {
        JSONObject pad = child(child(keys, type), "padding");
        if (pad.length() == 0 && !type.equals("base"))
            return padding(type.equals("function") ? "base" : "function");
        return child(pad, "unpressed");
    }

    boolean isSeamless(String type) {
        JSONObject obj = child(keys, type);
        if (obj.has("seamless")) return obj.optBoolean("seamless", false);
        if (!type.equals("base")) return isSeamless(type.equals("function") ? "base" : "function");
        return false;
    }

    static JSONObject variant(JSONObject ref, boolean dark) {
        String prefix = dark ? "dark_" : "light_";
        for (String field : new String[]{"asset", "color"}) {
            JSONObject value = ref.optJSONObject(prefix + field);
            if (value != null) return value;
        }
        return ref;
    }

    Integer color(JSONObject ref, boolean dark) {
        String key = variant(ref, dark).optString("color");
        if (palette.opt(key) instanceof Number) return palette.optInt(key);
        if (key.length() == 8) try { return (int)Long.parseLong(key, 16); }
        catch (NumberFormatException ignored) { }
        return null;
    }

    JSONObject text(String type, String field) {
        String id = child(child(keys, type), field).optString("unpressed");
        return child(child(styles, id), "color");
    }

    JSONObject textStyleObj(String type, String field) {
        JSONObject ref = child(child(keys, type), field);
        String id = ref.optString("unpressed");
        if (id.isEmpty() && !"base".equals(type)) {
            ref = child(child(keys, "base"), field);
            id = ref.optString("unpressed");
        }
        return child(styles, id);
    }

    String topContentAlignment(String type) {
        JSONObject ref = child(child(keys, type), "top_text_style");
        String align = ref.optString("top_content_alignment", "");
        if (align.isEmpty() && "base".equals(type)) {
            return "CENTER";
        }
        return align.isEmpty() ? "CENTER" : align;
    }

    JSONObject icon(String name) {
        return name == null ? null : icons.optJSONObject(name);
    }

    Integer iconColor(String type, boolean dark) {
        JSONObject ic = child(child(keys, type), "icon_color");
        if (ic.length() == 0 && "arrow".equals(type)) {
            ic = child(child(keys, "function"), "icon_color");
        }
        if (ic.length() == 0 && !"function".equals(type)) {
            ic = child(child(keys, "function"), "icon_color");
        }
        if (ic.length() == 0 && !"shift".equals(type)) {
            ic = child(child(keys, "shift"), "icon_color");
        }
        if (ic.length() == 0) return null;
        return color(child(ic, "unpressed"), dark);
    }

    boolean textured(JSONObject ref) {
        return hasImageTexture(ref, 0) || hasGradient(ref, 0);
    }

    boolean hasImageTexture(JSONObject ref) {
        return hasImageTexture(ref, 0);
    }

    boolean hasGradient(JSONObject ref) {
        return hasGradient(ref, 0);
    }

    private boolean hasImageTexture(JSONObject ref, int depth) {
        if (ref == null || ref.length() == 0 || depth > 8) return false;
        for (boolean dark : new boolean[]{false, true}) {
            JSONObject a = child(assets, variant(ref, dark).optString("asset"));
            if (a.has("resolutions")) return true;
            org.json.JSONArray layers = a.optJSONArray("layers");
            if (layers != null) {
                for (int i = 0; i < layers.length(); i++) {
                    JSONObject shape = child(layers.optJSONObject(i), "asset");
                    if (shape.has("asset") && hasImageTexture(shape, depth + 1)) return true;
                }
            }
        }
        return false;
    }

    private boolean hasGradient(JSONObject ref, int depth) {
        if (ref == null || ref.length() == 0 || depth > 8) return false;
        for (boolean dark : new boolean[]{false, true}) {
            JSONObject a = child(assets, variant(ref, dark).optString("asset"));
            org.json.JSONArray layers = a.optJSONArray("layers");
            if (layers != null) {
                for (int i = 0; i < layers.length(); i++) {
                    JSONObject shape = child(layers.optJSONObject(i), "asset");
                    if (shape.optJSONObject("gradient") != null) return true;
                    if (shape.has("asset") && hasGradient(shape, depth + 1)) return true;
                }
            }
        }
        return false;
    }

    boolean hasTextures() {
        if (textured(child(layout,"background")) || textured(child(child(root,"toolbar"),"background"))) return true;
        for (Iterator<String> it=keys.keys();it.hasNext();) {
            String key=it.next();
            if (textured(background(key,false)) || textured(background(key,true))) return true;
        }
        return false;
    }

    JSONObject surface(String role) {
        switch (role) {
            case "backgroundColor": return child(layout,"background");
            case "keyBgColor": return background("base",false);
            case "funcKeyBgColor": return background("function",false);
            case "keyPressedColor": return background("base",true);
            case "toolbarBgColor": return child(child(root,"toolbar"),"background");
            default: return null;
        }
    }

    boolean supports(String role) {
        JSONObject ref=surface(role);
        if (ref!=null) return ref.length()>0;
        switch (role) {
            case "textColor": return text("base","text_style").length()>0;
            case "secondaryTextColor": return text("base","top_text_style").length()>0 || text("base_with_top_text","top_text_style").length()>0;
            case "spacebarBrandColor": return palette.has("light_spacebar_branding") || palette.has("dark_spacebar_branding") || palette.has("Spacebar Branding");
            case "accentColor": return palette.has("accent_color") || palette.has("dark_accent_color");
            default: return true;
        }
    }

    private void paint(JSONObject parent,String field,Integer value,boolean flat,int fallback,boolean dark,boolean seamless) throws Exception {
        JSONObject ref=parent.optJSONObject(field);
        if (ref==null) return;
        boolean texture=textured(ref);
        boolean flatten = flat || seamless;
        if (texture && !flatten) return;
        if (value==null && !(flatten && texture) && !seamless) return;
        JSONObject a=child(assets,variant(ref,dark).optString("asset"));
        if (!texture && a.has("layers")) {
            JSONObject copy=new JSONObject(a.toString());
            org.json.JSONArray layers=copy.getJSONArray("layers");
            boolean touched = false;
            for(int i=layers.length()-1;i>=0;i--) {
                JSONObject layer = layers.getJSONObject(i);
                if (seamless) {
                    layer.put("left", 0);
                    layer.put("right", 0);
                    layer.put("top", 0);
                    layer.put("bottom", 0);
                    touched = true;
                }
                JSONObject shape=child(layer,"asset");
                if (seamless && shape.has("corners")) {
                    JSONObject corners = shape.getJSONObject("corners");
                    corners.put("top_left_radius", 0);
                    corners.put("top_right_radius", 0);
                    corners.put("bottom_left_radius", 0);
                    corners.put("bottom_right_radius", 0);
                }
                if (value != null && shape.has("solid")) {
                    shape.put("solid",literal(value));
                    touched = true;
                    if (!seamless) break;
                }
            }
            if (touched) {
                String tag = (value != null ? Integer.toHexString(value) : "orig") + (seamless ? "_s" : "");
                String id="studio_"+tag+"_"+variant(ref,dark).optString("asset");
                assets.put(id,copy);
                parent.put(field,new JSONObject().put("asset",id));
                return;
            }
        }
        if (value==null) {
            JSONObject fb=child(a,"fallback_color");
            Integer c=color(fb,dark);
            if (c==null || (c>>>24)==0) c=color(fb,!dark);
            value=c!=null && (c>>>24)!=0 ? c : fallback;
        }
        parent.put(field,literal(value));
    }

    private JSONObject literal(int value) throws Exception {
        String key = String.format(java.util.Locale.ROOT, "studio_%08X", value);
        JSONObject pal = root.optJSONObject("palette");
        if (pal == null) {
            pal = palette;
            root.put("palette", pal);
        }
        pal.put(key, value);
        palette.put(key, value);
        return new JSONObject().put("color", key);
    }

    private static boolean isDarkColor(int argb) {
        int r = (argb >> 16) & 0xff, g = (argb >> 8) & 0xff, b = argb & 0xff;
        return (r * 299 + g * 587 + b * 114) < 128000;
    }

    void apply(ThemeStudioEngine.ThemeConfig c) throws Exception {
        boolean dark = "DARK".equalsIgnoreCase(root.optString("shade"));
        if (c.backgroundColor != null) dark = isDarkColor(c.backgroundColor);
        else if (c.keyBgColor != null) dark = isDarkColor(c.keyBgColor);
        else if (!dark && palette.has("dark_background_color")) dark = true;
        int bg=dark?0xff202124:0xffe5e7eb, key=dark?0xff393b40:0xffffffff;
        int funcFallback = dark ? 0xff2b2d31 : 0xffd5d8de;
        boolean seamless = c.seamless == ThemeStudioEngine.ON;
        paint(layout,"background",c.backgroundColor,c.forceFlatColors,bg,dark,false);
        paint(child(root,"toolbar"),"background",c.toolbarBgColor,c.forceFlatColors,c.backgroundColor!=null?c.backgroundColor:bg,dark,false);
        if (c.spacebarBrandColor!=null && palette.has("Spacebar Branding")) palette.put("Spacebar Branding",c.spacebarBrandColor);
        for (Iterator<String> it=keys.keys();it.hasNext();) {
            String type=it.next();
            JSONObject obj=child(keys,type), states=child(obj,"background");
            boolean normal=type.startsWith("base") || type.equals("numbers") || type.equals("spacebar") || type.equals("lssb");
            paint(states,"unpressed",normal?c.keyBgColor:c.funcKeyBgColor,c.forceFlatColors,normal?key:funcFallback,dark,seamless);
            paint(states,"pressed",c.keyPressedColor,c.forceFlatColors,0xff7285a5,dark,seamless);
            for (String field:new String[]{"text_style","top_text_style"}) {
                boolean isTop = field.equals("top_text_style");
                if (isTop && c.hideSecondary) continue;
                Integer value = isTop ? c.secondaryTextColor : c.textColor;
                boolean scaleOnly = isTop && value == null && c.secondaryOpacityPercent < 100;
                if (value == null && !scaleOnly) continue;
                JSONObject refs=child(obj,field);
                for(String state:new String[]{"pressed","unpressed"}) {
                    String id=refs.optString(state);
                    JSONObject src=styles.optJSONObject(id);
                    if(src==null) continue;
                    Integer resolved = value != null ? value : color(child(src, "color"), dark);
                    if (resolved == null) continue;
                    int finalColor = isTop
                            ? (resolved & 0xffffff) | (Math.round((resolved >>> 24) * c.secondaryOpacityPercent / 100f) << 24)
                            : resolved;
                    String name="studio_"+field+"_"+id;
                    styles.put(name,new JSONObject(src.toString()).put("color",literal(finalColor)));
                    refs.put(state,name);
                }
            }
        }
    }
}
