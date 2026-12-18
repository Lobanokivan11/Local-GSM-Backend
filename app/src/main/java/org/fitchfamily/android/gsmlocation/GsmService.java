package org.fitchfamily.android.gsmlocation;

import android.content.Context;
import android.location.Location;
import android.os.Build;
import android.os.SystemClock;
import android.telephony.CellInfo;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyManager;
import android.util.Log;

import androidx.annotation.Nullable;
import org.fitchfamily.android.gsmlocation.Settings;
import org.microg.nlp.api.LocationBackendService;

import java.util.List;

import static org.fitchfamily.android.gsmlocation.LogUtils.makeLogTag;

public class GsmService extends LocationBackendService {
    private static final String TAG = makeLogTag("service");
    private static final boolean DEBUG = Config.DEBUG;
    private TelephonyHelper th;
    private TelephonyManager.CellInfoCallback cellInfoCallback = null;
    private TelephonyManager tm = null;
    private Location lastKnownLocation = null;
    private boolean seenCellInfoChanged = false;
    private Context context = null;

    final PhoneStateListener listener = new PhoneStateListener() {
        @Override
        public void onCellInfoChanged(List<CellInfo> cellInfo) {
            if (DEBUG) Log.d(TAG, "onCellInfoChanged(): " + (cellInfo != null ? cellInfo.toString() : "null"));
            processCellInfo(cellInfo);
        }
    };

    private void updateTimestamps(@Nullable Location location) {
        if (location != null) {
            location.setTime(System.currentTimeMillis());
            if (Build.VERSION.SDK_INT >= 17) {
                location.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            }
        }
    }

    private synchronized void processCellInfo(@Nullable List<CellInfo> cellInfo) {
        if (th == null || context == null) return;
        Location location = th.getLocationEstimate(cellInfo);
        boolean rememberLastKnownLocation = Settings.with(context).rememberLastKnownLocation();
        if (location != null || !rememberLastKnownLocation) {
            lastKnownLocation = location;
            updateTimestamps(lastKnownLocation);
            if (lastKnownLocation != null) {
                report(lastKnownLocation);
            }
        }
        if (cellInfo != null && !cellInfo.isEmpty()) {
            seenCellInfoChanged = true;
        }
    }

    @Override
    protected synchronized Location update() {
        if (DEBUG) Log.d(TAG, "update()");

        if (Build.VERSION.SDK_INT >= 29 && tm != null) {
            if (cellInfoCallback == null) {
                cellInfoCallback = new TelephonyManager.CellInfoCallback() {
                    @Override
                    public void onCellInfo(@Nullable List<CellInfo> cellInfo) {
                        if (DEBUG) Log.v(TAG, "onCellInfo() callback!");
                        processCellInfo(cellInfo);
                    }

                    @Override
                    public void onError(int errorCode, @Nullable Throwable detail) {
                        String msg = (detail != null) ? detail.getMessage() : "no details";
                        Log.e(TAG, "onError() code: " + errorCode + ", detail: " + msg);
                    }
                };
            }
            try {
                tm.requestCellInfoUpdate(getMainExecutor(), cellInfoCallback);
            } catch (SecurityException e) {
                Log.e(TAG, "Missing location permission for requestCellInfoUpdate", e);
            }
        }

        if (!seenCellInfoChanged) {
            processCellInfo(null);
        }

        updateTimestamps(lastKnownLocation);
        return lastKnownLocation;
    }

    @Override
    protected synchronized void onOpen() {
        if (DEBUG) Log.d(TAG, "onOpen()");
        context = getApplicationContext();
        th = new TelephonyHelper(context);
        tm = (TelephonyManager) context.getSystemService(Context.TELEPHONY_SERVICE);
        if (tm != null && Build.VERSION.SDK_INT >= 29) {
            try {
                tm.listen(listener, PhoneStateListener.LISTEN_CELL_INFO);
            } catch (SecurityException e) {
                Log.e(TAG, "Missing permission for PhoneStateListener", e);
            }
        }
    }

    @Override
    protected synchronized void onClose() {
        if (DEBUG) Log.d(TAG, "onClose()");
        if (tm != null && Build.VERSION.SDK_INT >= 29) {
            tm.listen(listener, PhoneStateListener.LISTEN_NONE);
        }
        super.onClose();
    }
}
