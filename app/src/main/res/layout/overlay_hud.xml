<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/hudRoot"
    android:layout_width="285dp"
    android:layout_height="wrap_content"
    android:background="@drawable/bg_hud_card"
    android:orientation="vertical"
    android:padding="12dp">

    <LinearLayout android:layout_width="match_parent" android:layout_height="wrap_content" android:gravity="center_vertical" android:orientation="horizontal">
        <TextView android:layout_width="0dp" android:layout_height="wrap_content" android:layout_weight="1" android:text="● AI Vision Pro" android:textColor="#22D3EE" android:textSize="13sp" android:textStyle="bold" />
        <TextView android:id="@+id/btnMin" android:layout_width="30dp" android:layout_height="30dp" android:gravity="center" android:text="−" android:textColor="#FFFFFF" android:textSize="18sp" />
        <TextView android:id="@+id/btnClose" android:layout_width="30dp" android:layout_height="30dp" android:gravity="center" android:text="×" android:textColor="#FFFFFF" android:textSize="18sp" />
    </LinearLayout>

    <LinearLayout android:id="@+id/hudBody" android:layout_width="match_parent" android:layout_height="wrap_content" android:layout_marginTop="10dp" android:orientation="horizontal" android:gravity="center_vertical">
        <FrameLayout android:layout_width="75dp" android:layout_height="75dp" android:background="@drawable/bg_pill_wait">
            <LinearLayout android:layout_width="match_parent" android:layout_height="match_parent" android:gravity="center" android:orientation="vertical">
                <TextView android:id="@+id/tvScore" android:layout_width="wrap_content" android:layout_height="wrap_content" android:text="0" android:textColor="#FFFFFF" android:textSize="24sp" android:textStyle="bold" />
                <TextView android:layout_width="wrap_content" android:layout_height="wrap_content" android:text="Score" android:textColor="#94A3B8" android:textSize="9sp" />
            </LinearLayout>
        </FrameLayout>
        <LinearLayout android:layout_width="0dp" android:layout_height="wrap_content" android:layout_marginStart="12dp" android:layout_weight="1" android:orientation="vertical">
            <TextView android:id="@+id/tvSignalPill" android:layout_width="match_parent" android:layout_height="42dp" android:background="@drawable/bg_pill_wait" android:gravity="center" android:text="⏳ WAIT" android:textColor="#FFFFFF" android:textSize="15sp" android:textStyle="bold" />
            <TextView android:id="@+id/tvCandlesInfo" android:layout_width="match_parent" android:layout_height="wrap_content" android:layout_marginTop="6dp" android:gravity="center" android:text="M1 • 0 شمعة" android:textColor="#E2E8F0" android:textSize="10sp" />
        </LinearLayout>
    </LinearLayout>

    <View android:layout_width="match_parent" android:layout_height="1dp" android:layout_marginTop="8dp" android:layout_marginBottom="6dp" android:background="#33FFFFFF" />

    <TextView android:id="@+id/tvBreakdown" android:layout_width="match_parent" android:layout_height="wrap_content" android:text="EMA: -- | RSI: --" android:textColor="#CBD5E1" android:textSize="10sp" android:fontFamily="monospace" />

    <TextView android:id="@+id/tvConflictWarning" android:layout_width="match_parent" android:layout_height="wrap_content" android:layout_marginTop="4dp" android:gravity="center" android:text="" android:textColor="#FBBF24" android:textSize="10sp" android:textStyle="bold" android:visibility="gone" />
</LinearLayout>
