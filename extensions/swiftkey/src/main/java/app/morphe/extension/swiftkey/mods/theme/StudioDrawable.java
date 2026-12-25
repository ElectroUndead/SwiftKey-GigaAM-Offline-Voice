package app.morphe.extension.swiftkey.mods.theme;

import android.content.Context;
import android.graphics.drawable.*;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.InputStream;
import java.util.HashMap;

final class StudioDrawable {
    private final Context context;
    private final String dir;
    private final float density;
    private final HashMap<String, Drawable.ConstantState> cache=new HashMap<>();
    StudioDrawable(Context context,String dir) {
        this.context=context;
        this.dir=dir;
        density=context.getResources().getDisplayMetrics().density;
    }

    private int px(JSONObject obj,String key) { return Math.round((float)obj.optDouble(key,0)*density); }

    Drawable render(StudioStyle style,JSONObject ref,boolean dark,Drawable fallback) {
        return render(style,ref,dark,fallback,0);
    }

    private Drawable render(StudioStyle style,JSONObject ref,boolean dark,Drawable fallback,int depth) {
        if (depth>8) return fallback;
        try {
            ref=StudioStyle.variant(ref,dark);
            Integer color=style.color(ref,dark);
            if(color!=null) return new ColorDrawable(color);
            JSONObject asset=style.assets.getJSONObject(ref.getString("asset"));
            JSONObject res=asset.optJSONObject("resolutions");
            if(res!=null) {
                String path="";
                float best=Float.MAX_VALUE;
                String[] names={"ldpi","mdpi","hdpi","xhdpi","xxhdpi","xxxhdpi"};
                float[] scales={.75f,1,1.5f,2,3,4};
                for(int i=0;i<names.length;i++) {
                    float distance=Math.abs(density-scales[i]);
                    if(distance>best || !res.has(names[i])) continue;
                    best=distance;
                    path=res.getJSONObject(names[i]).getString("path");
                }
                if(path.isEmpty() || path.contains("..")) return fallback;
                Drawable.ConstantState state=cache.get(path);
                if(state!=null) return state.newDrawable(context.getResources());
                InputStream custom = ThemeStudioRuntime.openCustomThemeAsset(path);
                try(InputStream in=custom != null ? custom : context.getAssets().open("themes/"+dir+"/"+path)) {
                    Drawable result=Drawable.createFromStream(in,path);
                    if(result==null) return fallback;
                    cache.put(path,result.getConstantState());
                    return result;
                }
            }
            JSONArray layers=asset.getJSONArray("layers");
            Drawable[] parts=new Drawable[layers.length()];
            for(int i=0;i<parts.length;i++) {
                JSONObject shape=layers.getJSONObject(i).getJSONObject("asset");
                if (shape.has("asset")) {
                    parts[i]=render(style,shape,dark,fallback,depth+1);
                    continue;
                }
                GradientDrawable g=new GradientDrawable();
                JSONObject grad=shape.optJSONObject("gradient");
                if(grad!=null) {
                    int start=style.color(grad.getJSONObject("start_color"),dark);
                    int end=style.color(grad.getJSONObject("end_color"),dark);
                    Integer mid=style.color(StudioStyle.child(grad,"center_color"),dark);
                    g.setOrientation(GradientDrawable.Orientation.valueOf(grad.optString("angle","TOP_BOTTOM")));
                    g.setColors(mid==null?new int[]{start,end}:new int[]{start,mid,end});
                } else {
                    Integer solid=style.color(StudioStyle.child(shape,"solid"),dark);
                    g.setColor(solid==null?0:solid);
                }
                JSONObject corners=StudioStyle.child(shape,"corners");
                float a=px(corners,"top_left_radius"),b=px(corners,"top_right_radius"),c=px(corners,"bottom_right_radius"),d=px(corners,"bottom_left_radius");
                g.setCornerRadii(new float[]{a,a,b,b,c,c,d,d});
                if("OVAL".equals(shape.optString("shape"))) g.setShape(GradientDrawable.OVAL);
                JSONObject stroke=shape.optJSONObject("stroke");
                if(stroke!=null) g.setStroke(px(stroke,"width"),style.color(stroke.getJSONObject("color"),dark));
                parts[i]=g;
            }
            LayerDrawable result=new LayerDrawable(parts);
            for(int i=0;i<parts.length;i++) {
                JSONObject l=layers.getJSONObject(i);
                result.setLayerInset(i,px(l,"left"),px(l,"top"),px(l,"right"),px(l,"bottom"));
            }
            return result;
        } catch(Exception unsupported) { return fallback; }
    }
}
