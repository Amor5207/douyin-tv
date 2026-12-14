package com.android.douyin.tv.update;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import java.io.File;

/** API 19 兼容的安装器：走传统 ACTION_VIEW，应用内更新本已关闭，仅保留手动安装能力。 */
final class UpdateInstaller {
    static File pending;

    private UpdateInstaller() {}

    static boolean install(Activity a, File apk) {
        if (a == null || apk == null) return false;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.fromFile(apk), "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
