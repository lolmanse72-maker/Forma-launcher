package ua.dot.forma;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Percentage layout preserving placements when the window or orientation changes. */
final class HomeCanvas extends ViewGroup {
    static final class Layout extends ViewGroup.LayoutParams {
        final Profile.Item item;
        Layout(Profile.Item i){super(0,0);item=i;}
    }
    HomeCanvas(Context context){super(context);setClipChildren(true);setClipToPadding(true);}
    @Override protected ViewGroup.LayoutParams generateDefaultLayoutParams(){
        Profile.Item i=new Profile.Item();i.w=.4f;i.h=.17f;return new Layout(i);
    }
    @Override protected boolean checkLayoutParams(ViewGroup.LayoutParams params){return params instanceof Layout;}
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int w=MeasureSpec.getSize(widthSpec),h=MeasureSpec.getSize(heightSpec);
        setMeasuredDimension(w,h);
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);Profile.Item item=((Layout)child.getLayoutParams()).item;
            measureCard(child,item,w,h);
        }
    }
    private void measureCard(View child,Profile.Item item,int w,int h){
        int cw=Math.max(0,Math.min(w,Math.round(w*item.w))),ch=Math.max(0,Math.min(h,Math.round(h*item.h)));
        child.measure(MeasureSpec.makeMeasureSpec(cw,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(ch,MeasureSpec.EXACTLY));
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        for(int i=0;i<getChildCount();i++){
            View child=getChildAt(i);Profile.Item item=((Layout)child.getLayoutParams()).item;
            place(child,item,right-left,bottom-top);
        }
    }
    private void place(View child,Profile.Item item,int w,int h){
        int cw=child.getMeasuredWidth(),ch=child.getMeasuredHeight();
        int x=Math.max(0,Math.min(w-cw,Math.round(w*item.x))),y=Math.max(0,Math.min(h-ch,Math.round(h*item.y)));
        child.layout(x,y,x+cw,y+ch);
    }
    void placeDuringGesture(View child,Profile.Item item,boolean resize){
        int w=getWidth(),h=getHeight();
        if(resize)measureCard(child,item,w,h);
        place(child,item,w,h);
        invalidate();
    }
}
