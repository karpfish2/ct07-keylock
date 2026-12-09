package io.github.keylock;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.SystemClock;

import java.util.List;

/**
 * Что сейчас играет: активные MediaSession всех приложений (MediaSessionManager).
 * Нужно MEDIA_CONTENT_CONTROL (privileged): без него карточки просто нет.
 */
final class NowPlaying {
    interface Listener {
        void onNowPlayingChanged();
    }

    private final MediaSessionManager msm;
    private final Handler handler;
    private final Listener listener;
    private MediaController ctl;
    private boolean started;

    private final MediaSessionManager.OnActiveSessionsChangedListener sessions =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> list) {
                    pick(list);
                }
            };

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            repick();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            repick();
        }

        @Override
        public void onSessionDestroyed() {
            repick();
        }
    };

    NowPlaying(Context c, Handler handler, Listener listener) {
        msm = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
        this.handler = handler;
        this.listener = listener;
    }

    void start() {
        if (started || msm == null) return;
        started = true;
        try {
            msm.addOnActiveSessionsChangedListener(sessions, null, handler);
        } catch (SecurityException ignored) {
            // нет MEDIA_CONTENT_CONTROL (не priv-app)
        }
        repick();
    }

    void stop() {
        if (!started) return;
        started = false;
        try {
            msm.removeOnActiveSessionsChangedListener(sessions);
        } catch (Exception ignored) {
        }
        setController(null);
    }

    private void repick() {
        if (!started) return;
        List<MediaController> list = null;
        try {
            list = msm.getActiveSessions(null);
        } catch (SecurityException ignored) {
        }
        pick(list);
    }

    /** Играющая сессия, иначе первая на паузе с metadata. Список уже упорядочен системой по приоритету. */
    private void pick(List<MediaController> list) {
        if (!started) return;
        MediaController best = null;
        if (list != null) {
            for (MediaController m : list) {
                int s = state(m);
                if ((s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING)
                        && m.getMetadata() != null) {
                    best = m;
                    break;
                }
            }
            if (best == null) {
                for (MediaController m : list) {
                    if (state(m) == PlaybackState.STATE_PAUSED && m.getMetadata() != null) {
                        best = m;
                        break;
                    }
                }
            }
        }
        setController(best);
        listener.onNowPlayingChanged();
    }

    private void setController(MediaController m) {
        if (ctl != null && m != null && ctl.getSessionToken().equals(m.getSessionToken())) return;
        if (ctl != null) ctl.unregisterCallback(cb);
        ctl = m;
        if (ctl != null) ctl.registerCallback(cb, handler);
    }

    private static int state(MediaController m) {
        PlaybackState s = m.getPlaybackState();
        return s == null ? PlaybackState.STATE_NONE : s.getState();
    }

    boolean active() {
        return ctl != null;
    }

    boolean playing() {
        if (ctl == null) return false;
        int s = state(ctl);
        return s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_BUFFERING;
    }

    String title() {
        MediaMetadata m = ctl == null ? null : ctl.getMetadata();
        if (m == null) return null;
        String t = m.getString(MediaMetadata.METADATA_KEY_TITLE);
        if (t == null || t.isEmpty()) t = m.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        return t == null || t.isEmpty() ? "Без названия" : t;
    }

    String artist() {
        MediaMetadata m = ctl == null ? null : ctl.getMetadata();
        if (m == null) return "";
        String[] keys = {MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, MediaMetadata.METADATA_KEY_ALBUM};
        for (String k : keys) {
            String s = m.getString(k);
            if (s != null && !s.isEmpty()) return s;
        }
        return "";
    }

    long duration() {
        MediaMetadata m = ctl == null ? null : ctl.getMetadata();
        long d = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        return d > 0 ? d : 0;
    }

    /** Позиция сейчас: последняя известная плюс прошедшее время при игре. */
    long position() {
        PlaybackState s = ctl == null ? null : ctl.getPlaybackState();
        if (s == null) return 0;
        long p = s.getPosition();
        if (s.getState() == PlaybackState.STATE_PLAYING && s.getLastPositionUpdateTime() > 0) {
            p += (long) ((SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed());
        }
        long d = duration();
        if (d > 0 && p > d) p = d;
        return p < 0 ? 0 : p;
    }

    boolean canSeek() {
        PlaybackState s = ctl == null ? null : ctl.getPlaybackState();
        return s != null && (s.getActions() & PlaybackState.ACTION_SEEK_TO) != 0;
    }

    void playPause() {
        if (ctl == null) return;
        if (playing()) ctl.getTransportControls().pause();
        else ctl.getTransportControls().play();
    }

    void prev() {
        if (ctl != null) ctl.getTransportControls().skipToPrevious();
    }

    void next() {
        if (ctl != null) ctl.getTransportControls().skipToNext();
    }

    void seekTo(long ms) {
        if (ctl != null) ctl.getTransportControls().seekTo(ms < 0 ? 0 : ms);
    }

    /** Для плееров без SEEK_TO: их собственная перемотка. */
    void step(int dir) {
        if (ctl == null) return;
        if (dir > 0) ctl.getTransportControls().fastForward();
        else ctl.getTransportControls().rewind();
    }
}
