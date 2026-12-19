/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLUtils;
import android.os.Looper;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.Stories.recorder.StoryEntry;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.egl.EGLSurface;
import javax.microedition.khronos.opengles.GL10;

public class FilterGLThread extends DispatchQueue {

    private static final int EGL_CONTEXT_CLIENT_VERSION = 0x3098;
    private static final int EGL_OPENGL_ES2_BIT = 4;
    private final Object outputLock = new Object();
    private SurfaceTexture surfaceTexture;
    private boolean releaseOutput;
    private EGL10 egl10;
    private EGLDisplay eglDisplay;
    private EGLContext eglContext;
    private EGLSurface eglSurface;
    private volatile boolean initied;
    private volatile boolean shuttingDown;
    private boolean isVideo;

    private volatile int surfaceWidth;
    private volatile int surfaceHeight;

    private Bitmap currentBitmap;
    private int orientation;

    private SurfaceTexture videoSurfaceTexture;
    private boolean updateSurface;
    private float[] videoTextureMatrix = new float[16];
    private int[] videoTexture = new int[1];
    private boolean videoFrameAvailable;

    private boolean uiBlurEnabled;
    private final BlurringShader.BlurManager blurManager;
    private volatile BlurringShader uiBlur;

    private FilterShaders filterShaders;

    private int simpleShaderProgram;
    private int simplePositionHandle;
    private int simpleInputTexCoordHandle;
    private int simpleSourceImageHandle;

    private int simpleOESShaderProgram;
    private int simpleOESPositionHandle;
    private int simpleOESMatrixHandle;
    private int simpleOESInputTexCoordHandle;
    private int simpleOESSourceImageHandle;

    private boolean blurred;
    private int renderBufferWidth;
    private int renderBufferHeight;
    private int videoWidth;
    private int videoHeight;

    private FloatBuffer textureBuffer;

    private boolean renderDataSet;

    private long lastRenderCallTime;

    public interface FilterGLThreadVideoDelegate {
        void onVideoSurfaceCreated(SurfaceTexture surfaceTexture);
    }

    private FilterGLThreadVideoDelegate videoDelegate;

    public FilterGLThread(SurfaceTexture surface, Bitmap bitmap, int bitmapOrientation, boolean mirror, StoryEntry.HDRInfo hdrInfo, boolean allowBitmapScaling, BlurringShader.BlurManager blurManager, int w, int h) {
        super("PhotoFilterGLThread", false);
        surfaceTexture = surface;
        surfaceWidth = w;
        surfaceHeight = h;
        currentBitmap = bitmap;
        orientation = bitmapOrientation;
        this.blurManager = blurManager;
        uiBlurEnabled = blurManager != null;
        if (uiBlurEnabled) {
            uiBlur = new BlurringShader(this);
            uiBlur.setBlurManager(blurManager);
        }

        filterShaders = new FilterShaders(isVideo = false, hdrInfo);
        filterShaders.setScaleBitmap(allowBitmapScaling);

        float[] textureCoordinates = {
                0.0f, 0.0f,
                1.0f, 0.0f,
                0.0f, 1.0f,
                1.0f, 1.0f,
        };
        if (mirror) {
            float temp = textureCoordinates[2];
            textureCoordinates[2] = textureCoordinates[0];
            textureCoordinates[0] = temp;

            temp = textureCoordinates[6];
            textureCoordinates[6] = textureCoordinates[4];
            textureCoordinates[4] = temp;
        }

        ByteBuffer bb = ByteBuffer.allocateDirect(textureCoordinates.length * 4);
        bb.order(ByteOrder.nativeOrder());
        textureBuffer = bb.asFloatBuffer();
        textureBuffer.put(textureCoordinates);
        textureBuffer.position(0);

        start(this::initializeRenderer);
    }

    public FilterGLThread(SurfaceTexture surface, FilterGLThreadVideoDelegate filterGLThreadVideoDelegate, StoryEntry.HDRInfo hdrInfo, BlurringShader.BlurManager blurManager, int w, int h) {
        super("VideoFilterGLThread", false);
        surfaceTexture = surface;
        surfaceWidth = w;
        surfaceHeight = h;
        videoDelegate = filterGLThreadVideoDelegate;
        this.blurManager = blurManager;
        uiBlurEnabled = blurManager != null;
        if (uiBlurEnabled) {
            uiBlur = new BlurringShader(this);
            uiBlur.setBlurManager(blurManager);
        }
        filterShaders = new FilterShaders(isVideo = true, hdrInfo);
        start(this::initializeRenderer);
    }

    public void updateHDRInfo(StoryEntry.HDRInfo hdrInfo) {
        postRunnable(() -> {
            if (!makeCurrentContext()) return;
            setupVideoShader(hdrInfo);
            filterShaders.updateHDRInfo(hdrInfo);
        });
    }

    public void setFilterGLThreadDelegate(FilterShaders.FilterShadersDelegate filterShadersDelegate) {
        postRunnable(() -> filterShaders.setDelegate(filterShadersDelegate));
    }

    private boolean setupVideoShader(StoryEntry.HDRInfo hdrInfo) {
        String hdrProcessor = "";
        int hdrType = hdrInfo != null ? hdrInfo.getHDRType() : 0;
        if (hdrType == 1) {
            hdrProcessor = AndroidUtilities.readRes(R.raw.hdr2sdr_hlg);
        } else if (hdrType == 2) {
            hdrProcessor = AndroidUtilities.readRes(R.raw.hdr2sdr_pq);
        }

        int vertexShader;
        int fragmentShader;
        if (hdrType != 0) {
            vertexShader = FilterShaders.loadShader(GLES20.GL_VERTEX_SHADER, FilterShaders.simpleVertexVideoShaderCode);
            fragmentShader = FilterShaders.loadShader(GLES20.GL_FRAGMENT_SHADER, String.format(Locale.US, FilterShaders.simpleHdrToSdrFragmentShaderCode, hdrProcessor));
        } else {
            vertexShader = FilterShaders.loadShader(GLES20.GL_VERTEX_SHADER, FilterShaders.simpleVertexVideoShaderCode);
            fragmentShader = FilterShaders.loadShader(GLES20.GL_FRAGMENT_SHADER, "#extension GL_OES_EGL_image_external : require\n" + FilterShaders.simpleFragmentShaderCode.replace("sampler2D", "samplerExternalOES"));
        }

        if (vertexShader != 0 && fragmentShader != 0) {
            if (simpleOESShaderProgram != 0) {
                GLES20.glDeleteProgram(simpleOESShaderProgram);
            }
            simpleOESShaderProgram = GLES20.glCreateProgram();
            GLES20.glAttachShader(simpleOESShaderProgram, vertexShader);
            GLES20.glAttachShader(simpleOESShaderProgram, fragmentShader);
            GLES20.glBindAttribLocation(simpleOESShaderProgram, 0, "position");
            GLES20.glBindAttribLocation(simpleOESShaderProgram, 1, "inputTexCoord");

            GLES20.glLinkProgram(simpleOESShaderProgram);
            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(simpleOESShaderProgram, GLES20.GL_LINK_STATUS, linkStatus, 0);
            if (linkStatus[0] == 0) {
                GLES20.glDeleteProgram(simpleOESShaderProgram);
                simpleOESShaderProgram = 0;
            } else {
                simpleOESPositionHandle = GLES20.glGetAttribLocation(simpleOESShaderProgram, "position");
                simpleOESInputTexCoordHandle = GLES20.glGetAttribLocation(simpleOESShaderProgram, "inputTexCoord");
                simpleOESSourceImageHandle = GLES20.glGetUniformLocation(simpleOESShaderProgram, "sourceImage");
                simpleOESMatrixHandle = GLES20.glGetUniformLocation(simpleOESShaderProgram, "videoMatrix");
            }
        } else {
            return false;
        }

        return true;
    }

    private boolean initGL() {
        egl10 = (EGL10) EGLContext.getEGL();

        eglDisplay = egl10.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == null || eglDisplay == EGL10.EGL_NO_DISPLAY) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.e("eglGetDisplay failed " + GLUtils.getEGLErrorString(egl10.eglGetError()));
            }
            return false;
        }

        int[] version = new int[2];
        if (!egl10.eglInitialize(eglDisplay, version)) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.e("eglInitialize failed " + GLUtils.getEGLErrorString(egl10.eglGetError()));
            }
            return false;
        }

        int[] configsCount = new int[1];
        EGLConfig[] configs = new EGLConfig[1];
        int[] configSpec = new int[] {
                EGL10.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
                EGL10.EGL_RED_SIZE, 8,
                EGL10.EGL_GREEN_SIZE, 8,
                EGL10.EGL_BLUE_SIZE, 8,
                EGL10.EGL_ALPHA_SIZE, 8,
                EGL10.EGL_DEPTH_SIZE, 0,
                EGL10.EGL_STENCIL_SIZE, 0,
                EGL10.EGL_NONE
        };
        EGLConfig eglConfig;
        if (!egl10.eglChooseConfig(eglDisplay, configSpec, configs, 1, configsCount)) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.e("eglChooseConfig failed " + GLUtils.getEGLErrorString(egl10.eglGetError()));
            }
            return false;
        } else if (configsCount[0] > 0) {
            eglConfig = configs[0];
        } else {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.e("eglConfig not initialized");
            }
            return false;
        }

        int[] attrib_list = { EGL_CONTEXT_CLIENT_VERSION, 2, EGL10.EGL_NONE };
        EGLContext parentContext = blurManager != null ? blurManager.getParentContext() : EGL10.EGL_NO_CONTEXT;
        eglContext = egl10.eglCreateContext(eglDisplay, eglConfig, parentContext, attrib_list);
        if (eglContext == null || eglContext == EGL10.EGL_NO_CONTEXT) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.e("eglCreateContext failed " + GLUtils.getEGLErrorString(egl10.eglGetError()));
            }
            return false;
        }
        if (blurManager != null) {
            blurManager.acquiredContext(eglContext);
        }

        if (surfaceTexture instanceof SurfaceTexture) {
            eglSurface = egl10.eglCreateWindowSurface(eglDisplay, eglConfig, surfaceTexture, null);
        } else {
            return false;
        }

        if (eglSurface == null || eglSurface == EGL10.EGL_NO_SURFACE) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.e("createWindowSurface failed " + GLUtils.getEGLErrorString(egl10.eglGetError()));
            }
            return false;
        }
        if (!egl10.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
            if (BuildVars.LOGS_ENABLED) {
                FileLog.e("eglMakeCurrent failed " + GLUtils.getEGLErrorString(egl10.eglGetError()));
            }
            return false;
        }

        int vertexShader = FilterShaders.loadShader(GLES20.GL_VERTEX_SHADER, FilterShaders.simpleVertexShaderCode);
        int fragmentShader = FilterShaders.loadShader(GLES20.GL_FRAGMENT_SHADER, FilterShaders.simpleFragmentShaderCode);
        if (vertexShader != 0 && fragmentShader != 0) {
            simpleShaderProgram = GLES20.glCreateProgram();
            GLES20.glAttachShader(simpleShaderProgram, vertexShader);
            GLES20.glAttachShader(simpleShaderProgram, fragmentShader);
            GLES20.glBindAttribLocation(simpleShaderProgram, 0, "position");
            GLES20.glBindAttribLocation(simpleShaderProgram, 1, "inputTexCoord");

            GLES20.glLinkProgram(simpleShaderProgram);
            int[] linkStatus = new int[1];
            GLES20.glGetProgramiv(simpleShaderProgram, GLES20.GL_LINK_STATUS, linkStatus, 0);
            if (linkStatus[0] == 0) {
                GLES20.glDeleteProgram(simpleShaderProgram);
                simpleShaderProgram = 0;
            } else {
                simplePositionHandle = GLES20.glGetAttribLocation(simpleShaderProgram, "position");
                simpleInputTexCoordHandle = GLES20.glGetAttribLocation(simpleShaderProgram, "inputTexCoord");
                simpleSourceImageHandle = GLES20.glGetUniformLocation(simpleShaderProgram, "sourceImage");
            }
        } else {
            return false;
        }

        if (!setupVideoShader(null)) {
            return false;
        }

        int w;
        int h;
        if (currentBitmap != null) {
            w = currentBitmap.getWidth();
            h = currentBitmap.getHeight();
        } else {
            w = videoWidth;
            h = videoHeight;
        }

        if (videoDelegate != null) {
            GLES20.glGenTextures(1, videoTexture, 0);

            android.opengl.Matrix.setIdentityM(videoTextureMatrix, 0);
            videoSurfaceTexture = new SurfaceTexture(videoTexture[0]);
            videoSurfaceTexture.setOnFrameAvailableListener(surfaceTexture -> requestRender(false, true, true));

            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture[0]);
            GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL10.GL_TEXTURE_MAG_FILTER, GL10.GL_LINEAR);
            GLES20.glTexParameterf(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL10.GL_TEXTURE_MIN_FILTER, GL10.GL_NEAREST);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL10.GL_TEXTURE_WRAP_S, GL10.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GL10.GL_TEXTURE_WRAP_T, GL10.GL_CLAMP_TO_EDGE);

        }

        if (uiBlurEnabled && uiBlur != null) {
            if (!uiBlur.setup(surfaceWidth / (float) surfaceHeight, true, blurManager.padding)) {
                FileLog.e("Failed to create uiBlurFramebuffer");
                uiBlurEnabled = false;
                uiBlur = null;
            }
        }

        if (!filterShaders.create()) {
            return false;
        }

        if (w != 0 && h != 0) {
            filterShaders.setRenderData(currentBitmap, orientation, videoTexture[0], w, h);
            renderDataSet = true;
            renderBufferWidth = filterShaders.getRenderBufferWidth();
            renderBufferHeight = filterShaders.getRenderBufferHeight();
        }

        return true;
    }

    public void setVideoSize(int width, int height) {
        postRunnable(() -> {
            if (!makeCurrentContext() || width <= 0 || height <= 0) return;
            if (videoWidth == width && videoHeight == height) {
                return;
            }
            videoWidth = width;
            videoHeight = height;
            int maxSide;
            switch (SharedConfig.getDevicePerformanceClass()) {
                case SharedConfig.PERFORMANCE_CLASS_HIGH:
                    maxSide = Math.min(1920, Math.max(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y));
                    break;
                case SharedConfig.PERFORMANCE_CLASS_AVERAGE:
                    maxSide = 1920;
                    break;
                case SharedConfig.PERFORMANCE_CLASS_LOW:
                default:
                    maxSide = 720;
                    break;
            }
            if (SharedConfig.getDevicePerformanceClass() == SharedConfig.PERFORMANCE_CLASS_LOW && (videoWidth > 1280 || videoHeight > 1280)) {
                videoWidth /= 2;
                videoHeight /= 2;
            }
            if (videoWidth > maxSide || videoHeight > maxSide) {
                if (videoWidth > videoHeight) {
                    videoHeight = (int) (videoHeight / ((float) maxSide / videoWidth));
                    videoWidth = maxSide;
                } else {
                    videoWidth = (int) (videoWidth / ((float) maxSide / videoHeight));
                    videoHeight = maxSide;
                }
            }
            renderDataSet = false;
            setRenderData();
            drawRunnable.run();
        });
    }

    public void finish() {
        initied = false;
        filterShaders.releaseEnhanceBuffers();
        currentBitmap = null;
        boolean display = eglDisplay != null && eglDisplay != EGL10.EGL_NO_DISPLAY;
        boolean context = display && eglContext != null && eglContext != EGL10.EGL_NO_CONTEXT;
        if (videoSurfaceTexture != null) {
            videoSurfaceTexture.setOnFrameAvailableListener(null);
            videoSurfaceTexture.release();
            videoSurfaceTexture = null;
        }
        if (context && eglContext.equals(egl10.eglGetCurrentContext())) {
            egl10.eglMakeCurrent(eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
        }
        if (display && eglSurface != null && eglSurface != EGL10.EGL_NO_SURFACE) {
            egl10.eglDestroySurface(eglDisplay, eglSurface);
        }
        if (context) {
            if (blurManager != null) blurManager.destroyedContext(eglContext);
            egl10.eglDestroyContext(eglDisplay, eglContext);
        }
        if (display) egl10.eglTerminate(eglDisplay);
        eglSurface = null;
        eglContext = null;
        eglDisplay = null;
        SurfaceTexture output;
        synchronized (outputLock) {
            output = releaseOutput ? surfaceTexture : null;
            surfaceTexture = null;
        }
        if (output != null) output.release();
    }

    public boolean onOutputDestroyed(SurfaceTexture output) {
        final boolean releaseByView;
        synchronized (outputLock) {
            if (surfaceTexture != null && surfaceTexture != output) return true;
            releaseByView = surfaceTexture == null;
            releaseOutput = !releaseByView;
        }
        shutdown();
        return releaseByView;
    }

    private void setRenderData() {
        if (renderDataSet || videoWidth <= 0 || videoHeight <= 0) {
            return;
        }
        filterShaders.setRenderData(currentBitmap, orientation, videoTexture[0], videoWidth, videoHeight);
        renderDataSet = true;
        renderBufferWidth = filterShaders.getRenderBufferWidth();
        renderBufferHeight = filterShaders.getRenderBufferHeight();
    }

    private boolean makeCurrentContext() {
        if (!initied || shuttingDown || eglContext == null || eglSurface == null || eglDisplay == null) return false;
        if (!eglContext.equals(egl10.eglGetCurrentContext()) || !eglSurface.equals(egl10.eglGetCurrentSurface(EGL10.EGL_DRAW))) {
            if (!egl10.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.e("eglMakeCurrent failed " + GLUtils.getEGLErrorString(egl10.eglGetError()));
                }
                return false;
            }
        }
        return true;
    }

    private boolean filterTextureAvailable;
    private boolean renderingSnapshot;

    private final Runnable drawRunnable = () -> {
        if (!makeCurrentContext()) return;

        if (updateSurface) {
            videoSurfaceTexture.updateTexImage();
            videoSurfaceTexture.getTransformMatrix(videoTextureMatrix);
            setRenderData();
            updateSurface = false;
            filterShaders.onVideoFrameUpdate(videoTextureMatrix);
            videoFrameAvailable = true;
        }

        if (!renderDataSet) {
            return;
        }

        if (isVideo && !renderingSnapshot && filterShaders.drawOriginal()) {
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);

            GLES20.glUseProgram(simpleOESShaderProgram);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, videoTexture[0]);

            GLES20.glUniform1i(simpleOESSourceImageHandle, 0);
            GLES20.glEnableVertexAttribArray(simpleOESInputTexCoordHandle);
            GLES20.glVertexAttribPointer(simpleOESInputTexCoordHandle, 2, GLES20.GL_FLOAT, false, 8, textureBuffer != null ? textureBuffer : filterShaders.getTextureBuffer());
            GLES20.glEnableVertexAttribArray(simpleOESPositionHandle);
            GLES20.glVertexAttribPointer(simpleOESPositionHandle, 2, GLES20.GL_FLOAT, false, 8, filterShaders.getVertexInvertBuffer());
            GLES20.glUniformMatrix4fv(simpleOESMatrixHandle, 1, false, videoTextureMatrix, 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            egl10.eglSwapBuffers(eglDisplay, eglSurface);

            if (uiBlur != null) {
                uiBlur.draw(videoTextureMatrix, videoTexture[0], videoWidth, videoHeight);
            }

            return;
        }

        if (videoDelegate == null || videoFrameAvailable) {
            GLES20.glViewport(0, 0, renderBufferWidth, renderBufferHeight);
            filterShaders.drawSkinSmoothPass();
            filterShaders.drawEnhancePass();
            if (videoDelegate == null) {
                filterShaders.drawSharpenPass();
            }
            filterShaders.drawCustomParamsPass();
            blurred = filterShaders.drawBlurPass();
            filterTextureAvailable = true;
        }

        if (filterTextureAvailable && !renderingSnapshot) {
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);

            int tex = filterShaders.getRenderTexture(blurred ? 0 : 1);

            GLES20.glUseProgram(simpleShaderProgram);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex);

            GLES20.glUniform1i(simpleSourceImageHandle, 0);
            GLES20.glEnableVertexAttribArray(simpleInputTexCoordHandle);
            GLES20.glVertexAttribPointer(simpleInputTexCoordHandle, 2, GLES20.GL_FLOAT, false, 8, textureBuffer != null ? textureBuffer : filterShaders.getTextureBuffer());
            GLES20.glEnableVertexAttribArray(simplePositionHandle);
            GLES20.glVertexAttribPointer(simplePositionHandle, 2, GLES20.GL_FLOAT, false, 8, filterShaders.getVertexBuffer());
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            egl10.eglSwapBuffers(eglDisplay, eglSurface);

            if (uiBlur != null) {
                uiBlur.draw(null, tex, renderBufferWidth, renderBufferHeight);
            }
        }
    };

    private Bitmap getRenderBufferBitmap() {
        if (renderBufferWidth <= 0 || renderBufferHeight <= 0
                || (long) renderBufferWidth * renderBufferHeight > Integer.MAX_VALUE / 4) return null;
        ByteBuffer buffer = ByteBuffer.allocateDirect(renderBufferWidth * renderBufferHeight * 4);
        GLES20.glReadPixels(0, 0, renderBufferWidth, renderBufferHeight, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer);
        if (GLES20.glGetError() != GLES20.GL_NO_ERROR) return null;
        Bitmap bitmap = Bitmap.createBitmap(renderBufferWidth, renderBufferHeight, Bitmap.Config.ARGB_8888);
        bitmap.copyPixelsFromBuffer(buffer);
        return bitmap;
    }

    public Bitmap getUiBlurBitmap() {
        BlurringShader shader = uiBlur;
        return shader == null || shuttingDown ? null : shader.getBitmap();
    }

    public void updateUiBlurTransform(Matrix matrix, int w, int h) {
        BlurringShader shader = uiBlur;
        if (shader == null || shuttingDown || matrix == null || w <= 0 || h <= 0) return;
        shader.updateTransform(matrix, w, h);
        requestRender(false);
    }

    public void updateUiBlurGradient(int top, int bottom) {
        BlurringShader shader = uiBlur;
        if (shader == null || shuttingDown) return;
        postRunnable(() -> {
            if (initied && !shuttingDown && uiBlur == shader) shader.updateGradient(top, bottom);
        });
    }

    public void updateUiBlurManager(BlurringShader.BlurManager manager) {
        BlurringShader shader = uiBlur;
        if (shader != null && !shuttingDown) shader.setBlurManager(manager);
    }

    private Bitmap readTexture() {
        if (!makeCurrentContext() || renderBufferWidth <= 0 || renderBufferHeight <= 0) return null;
        int target = filterShaders.getRenderFrameBuffer();
        int texture = filterShaders.getRenderTexture(blurred ? 0 : 1);
        if (target == 0 || texture == 0) return null;
        for (int i = 0; i < 8; i++) {
            int error = GLES20.glGetError();
            if (error == GLES20.GL_NO_ERROR) break;
            if (error == android.opengl.GLES32.GL_CONTEXT_LOST || i == 7) return null;
        }
        int[] previous = new int[1];
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, previous, 0);
        try {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D, texture, 0);
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) return null;
            return getRenderBufferBitmap();
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, previous[0]);
        }
    }

    private Bitmap captureTexture(boolean latest) {
        try {
            if (latest) {
                if (!initied || shuttingDown || !renderDataSet) return null;
                renderingSnapshot = true;
                try {
                    filterTextureAvailable = false;
                    filterShaders.requestUpdateBlurTexture();
                    drawRunnable.run();
                } finally {
                    renderingSnapshot = false;
                }
                if (!filterTextureAvailable) return null;
            }
            return readTexture();
        } catch (RuntimeException | OutOfMemoryError error) {
            FileLog.e(error, false);
            return null;
        }
    }

    public void getTextureAsync(org.telegram.messenger.Utilities.Callback<Bitmap> callback) {
        requestTexture(callback, false);
    }

    public void getFilteredTextureAsync(org.telegram.messenger.Utilities.Callback<Bitmap> callback) {
        requestTexture(callback, true);
    }

    private void requestTexture(org.telegram.messenger.Utilities.Callback<Bitmap> callback, boolean latest) {
        android.os.Handler main = new android.os.Handler(Looper.getMainLooper());
        AtomicReference<org.telegram.messenger.Utilities.Callback<Bitmap>> pending = new AtomicReference<>(callback);
        Runnable timeout = () -> {
            org.telegram.messenger.Utilities.Callback<Bitmap> result = pending.getAndSet(null);
            if (result != null) result.run(null);
        };
        if (shuttingDown || !isAlive()) {
            main.post(timeout);
            return;
        }
        main.postDelayed(timeout, 3000);
        if (!postRunnable(() -> {
            if (pending.get() == null) return;
            Bitmap bitmap = captureTexture(latest);
            if (!main.post(() -> {
                main.removeCallbacks(timeout);
                org.telegram.messenger.Utilities.Callback<Bitmap> result = pending.getAndSet(null);
                if (result != null && !shuttingDown) {
                    result.run(bitmap);
                } else {
                    if (bitmap != null) bitmap.recycle();
                    if (result != null) result.run(null);
                }
            }) && bitmap != null) bitmap.recycle();
        })) {
            main.removeCallbacks(timeout);
            main.post(timeout);
        }
    }

    public Bitmap getTexture() {
        if (shuttingDown || !initied || !isAlive()) return null;
        if (Thread.currentThread() == this) return captureTexture(false);
        CompletableFuture<Bitmap> task = new CompletableFuture<>();
        if (!postRunnable(() -> {
            if (task.isDone()) return;
            Bitmap bitmap = captureTexture(false);
            if (!task.complete(bitmap) && bitmap != null) bitmap.recycle();
        })) return null;
        try {
            return task.get(Looper.myLooper() == Looper.getMainLooper() ? 750 : 3000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException error) {
            FileLog.e(error, false);
        } catch (java.util.concurrent.TimeoutException ignored) {
        }
        if (!task.cancel(false) && !task.isCompletedExceptionally()) {
            Bitmap unused = task.getNow(null);
            if (unused != null) unused.recycle();
        }
        return null;
    }

    public void shutdown() {
        if (shuttingDown) return;
        shuttingDown = true;
        postRunnable(() -> {
            try {
                finish();
            } finally {
                Looper looper = Looper.myLooper();
                if (looper != null) looper.quitSafely();
            }
        });
    }

    public void setSurfaceTextureSize(int width, int height) {
        postRunnable(() -> {
            surfaceWidth = width;
            surfaceHeight = height;
        });
    }

    private void initializeRenderer() {
        if (shuttingDown) return;
        try {
            initied = initGL();
        } catch (RuntimeException | OutOfMemoryError error) {
            FileLog.e(error, false);
        }
        if (!initied) {
            finish();
        } else if (videoDelegate != null && videoSurfaceTexture != null) {
            final SurfaceTexture input = videoSurfaceTexture;
            AndroidUtilities.runOnUIThread(() -> {
                if (!shuttingDown && initied && input == videoSurfaceTexture) {
                    videoDelegate.onVideoSurfaceCreated(input);
                }
            });
        }
    }

    @Override
    public void run() {
        try {
            super.run();
        } finally {
            finish();
        }
    }

    public void requestRender(final boolean updateBlur) {
        requestRender(updateBlur, false, false);
    }

    public void requestRender(final boolean updateBlur, final boolean force, boolean surface) {
        postRunnable(() -> {
            if (updateBlur) {
                filterShaders.requestUpdateBlurTexture();
            }
            if (surface) {
                updateSurface = true;
            }
            long newTime = System.currentTimeMillis();
            if (force || Math.abs(lastRenderCallTime - newTime) > 30) {
                lastRenderCallTime = newTime;
                drawRunnable.run();
            }
        });
    }
}
