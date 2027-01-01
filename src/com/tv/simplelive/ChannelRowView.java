package com.tv.simplelive;
import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;

/** One focus target, fixed single-line columns; works in the wide list and narrow TV drawer. */
final class ChannelRowView extends LinearLayout {
    final TextView title,result;
    ChannelRowView(Context context){
        super(context);setOrientation(HORIZONTAL);setGravity(Gravity.CENTER_VERTICAL);setMinimumHeight(dp(52));
        setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);setFocusable(false);setClickable(false);
        title=new TextView(context);title.setTag("channel-title");title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);title.setMinWidth(0);
        title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);addView(title,new LinearLayout.LayoutParams(0,-2,1));
        result=new TextView(context);result.setTag("channel-result");result.setSingleLine(true);result.setEllipsize(TextUtils.TruncateAt.END);result.setTextSize(14);result.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);result.setMaxWidth(dp(132));
        result.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.leftMargin=dp(16);addView(result,rp);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    private int dp(int value){return (int)(value*getResources().getDisplayMetrics().density+.5f);}
    void bind(String name,String status,boolean header){
        setPadding(dp(header?12:28),dp(10),dp(12),dp(10));title.setText(name);title.setTextSize(header?19:17);title.setTextColor(header?0xFF81E2CB:0xFFFFFFFF);title.setTypeface(null,header?Typeface.BOLD:Typeface.NORMAL);
        result.setText(status);result.setTextColor(header?0xFF81E2CB:InspectionText.color(status));result.setTypeface(null,header?Typeface.BOLD:Typeface.NORMAL);
        setContentDescription(name+"，"+status);
    }
}
