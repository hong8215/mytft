package com.freeworld.tft;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 앱 안 업데이트: 설치 결과(PackageInstaller)와 업데이트 뒤 버블 다시 켜기(MY_PACKAGE_REPLACED) */
public class UpdateReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        try {
            String a = i == null ? null : i.getAction();
            if (UpdateInstaller.ACTION_RESULT.equals(a)) UpdateInstaller.onResult(c, i);
            else if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) UpdateInstaller.onReplaced(c);
        } catch (Throwable e) { android.util.Log.w("FWInstall", "receiver fail " + e); }
    }
}
