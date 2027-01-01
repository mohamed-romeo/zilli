package app.zilli.core;

import android.content.Context;
import android.hardware.usb.UsbDevice;
import android.view.SurfaceView;

import com.jiangdg.ausbc.MultiCameraClient;
import com.jiangdg.ausbc.callback.ICameraStateCallBack;
import com.jiangdg.ausbc.callback.IDeviceConnectCallBack;
import com.jiangdg.ausbc.callback.IPreviewDataCallBack;
import com.jiangdg.ausbc.camera.CameraUVC;
import com.jiangdg.ausbc.camera.bean.CameraRequest;
import com.jiangdg.ausbc.utils.CameraUtils;
import com.jiangdg.usb.USBMonitor;

import java.util.ArrayList;
import java.util.List;

/**
 * Thin Java wrapper over the UVC (libuvc / AUSBC) API: opens the first attached USB webcam and hands its NV21
 * frames to the listener. Java, because the vendored libuvc classes are plain Java and the Kotlin compiler cannot
 * always resolve their nested types across the module boundary. Visible light only; nothing is recorded.
 */
public final class UvcBridge {

    public interface Listener {
        void onStatus(String msg);

        void onError(String msg);

        void onFrame(byte[] nv21, int width, int height);
    }

    private final Context ctx;
    private final Listener listener;
    private MultiCameraClient client;
    private CameraUVC camera;
    private SurfaceView view;
    private boolean opening;
    private volatile boolean closed;

    public UvcBridge(Context ctx, Listener listener) {
        this.ctx = ctx;
        this.listener = listener;
    }

    private final IPreviewDataCallBack previewCb = new IPreviewDataCallBack() {
        @Override
        public void onPreviewData(byte[] data, int width, int height, IPreviewDataCallBack.DataFormat format) {
            if (data == null || closed) return;
            if (format != IPreviewDataCallBack.DataFormat.NV21) return;
            listener.onFrame(data, width, height);
        }
    };

    private final ICameraStateCallBack stateCb = new ICameraStateCallBack() {
        @Override
        public void onCameraState(MultiCameraClient.ICamera self, ICameraStateCallBack.State code, String msg) {
            if (code == ICameraStateCallBack.State.OPENED) listener.onStatus("كاميرا USB شغالة");
            else if (code == ICameraStateCallBack.State.ERROR) listener.onError("تعذّر تشغيل كاميرا USB: " + (msg == null ? "" : msg));
        }
    };

    private final IDeviceConnectCallBack deviceCb = new IDeviceConnectCallBack() {
        @Override
        public void onAttachDev(UsbDevice device) {
            if (device == null || closed) return;
            if (CameraUtils.INSTANCE.isUsbCamera(device)) {
                listener.onStatus("كاميرا USB موصولة: " + name(device));
                if (client != null) client.requestPermission(device);
            }
        }

        @Override
        public void onDetachDec(UsbDevice device) {
            if (closed) return;
            listener.onStatus("كاميرا USB اتفصلت");
            try { if (camera != null) camera.closeCamera(); } catch (Throwable ignored) { }
            camera = null;
        }

        @Override
        public void onConnectDev(UsbDevice device, USBMonitor.UsbControlBlock ctrlBlock) {
            if (device == null || ctrlBlock == null || closed) return;
            listener.onStatus("الصلاحية اتقبلت، بفتح الكاميرا…");
            CameraUVC c = new CameraUVC(ctx, device);
            c.setCameraStateCallBack(stateCb);
            c.setUsbControlBlock(ctrlBlock);
            c.addPreviewDataCallBack(previewCb);
            camera = c;
            openWhenReady();
        }

        @Override
        public void onDisConnectDec(UsbDevice device, USBMonitor.UsbControlBlock ctrlBlock) {
            try { if (camera != null) camera.closeCamera(); } catch (Throwable ignored) { }
            camera = null;
            if (!closed) listener.onStatus("كاميرا USB اتقفلت");
        }

        @Override
        public void onCancelDev(UsbDevice device) {
            if (!closed) listener.onError("صلاحية كاميرا USB اترفضت");
        }
    };

    /** Starts listening for USB cameras and opens the one already plugged in; [v] shows the live preview. */
    public void start(SurfaceView v) {
        this.view = v;
        if (client != null) {
            openWhenReady();
            return;
        }
        client = new MultiCameraClient(ctx, deviceCb);
        try {
            client.register();
        } catch (Throwable t) {
            listener.onError("تعذّر تشغيل مدير USB: " + t.getMessage());
        }
        List<UsbDevice> devs = new ArrayList<>();
        try {
            List<UsbDevice> all = client.getDeviceList(null);
            if (all != null) {
                for (UsbDevice d : all) {
                    if (CameraUtils.INSTANCE.isUsbCamera(d)) devs.add(d);
                }
            }
        } catch (Throwable ignored) { }
        if (devs.isEmpty()) {
            listener.onStatus("مفيش كاميرا USB موصولة");
            return;
        }
        UsbDevice d = devs.get(0);
        listener.onStatus("لقيت " + name(d) + "، بطلب الصلاحية…");
        client.requestPermission(d);
    }

    private void openWhenReady() {
        CameraUVC c = camera;
        SurfaceView v = view;
        if (c == null || v == null || closed || opening) return;
        if (v.getHolder().getSurface() == null || !v.getHolder().getSurface().isValid()) {
            listener.onStatus("مستني شاشة المعاينة");
            return;
        }
        opening = true;
        try {
            CameraRequest req = new CameraRequest.Builder()
                    .setPreviewWidth(640)
                    .setPreviewHeight(480)
                    .setRawPreviewData(true)
                    .setRenderMode(CameraRequest.RenderMode.NORMAL)
                    .setAspectRatioShow(false)
                    .create();
            c.openCamera(v, req);
        } catch (Throwable t) {
            opening = false;
            listener.onError("تعذّر فتح الكاميرا: " + t.getMessage());
        }
    }

    public void stop() {
        closed = true;
        try { if (camera != null) camera.closeCamera(); } catch (Throwable ignored) { }
        camera = null;
        try { if (client != null) client.unRegister(); } catch (Throwable ignored) { }
        try { if (client != null) client.destroy(); } catch (Throwable ignored) { }
        client = null;
        view = null;
        opening = false;
    }

    private static String name(UsbDevice d) {
        String n = d.getProductName();
        if (n == null || n.trim().isEmpty()) n = d.getDeviceName();
        return n == null ? "USB" : n;
    }
}
