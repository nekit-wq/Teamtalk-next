/*
 * Copyright (c) 2005-2018, BearWare.dk
 * 
 * Contact Information:
 *
 * Bjoern D. Rasmussen
 * Kirketoften 5
 * DK-8260 Viby J
 * Denmark
 * Email: contact@bearware.dk
 * Phone: +45 20 20 54 59
 * Web: http://www.bearware.dk
 *
 * This source code is part of the TeamTalk SDK owned by
 * BearWare.dk. Use of this file, or its compiled unit, requires a
 * TeamTalk SDK License Key issued by BearWare.dk.
 *
 * The TeamTalk SDK License Agreement along with its Terms and
 * Conditions are outlined in the file License.txt included with the
 * TeamTalk SDK distribution.
 *
 */

package org.nekit.ttproplus.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.SparseArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseExpandableListAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.util.LinkedList;
import java.util.Locale;
import java.util.Vector;

import dk.bearware.BitmapFormat;
import dk.bearware.DesktopWindow;
import dk.bearware.User;
import dk.bearware.UserState;
import dk.bearware.VideoFrame;
import org.nekit.ttproplus.backend.TeamTalkService;
import dk.bearware.events.ClientEventListener;
import org.nekit.ttproplus.R;
import org.nekit.ttproplus.gui.Utils;

public class MediaAdapter
extends BaseExpandableListAdapter
implements ClientEventListener.OnUserStateChangeListener,
ClientEventListener.OnUserVideoCaptureListener,
ClientEventListener.OnUserMediaFileVideoListener,
ClientEventListener.OnStreamMediaFileListener,
ClientEventListener.OnUserDesktopWindowListener {
	
    public static final String TAG = "bearware";

    private final LayoutInflater inflater;

    volatile TeamTalkService ttservice;
    Context context;
    static final int DESKTOP_SESSION = 0x00010000;
    static final int WEBCAM_SESSION = 0x00020000;
    static final int MEDIAFILE_SESSION = 0x00040000;
    static final int USERID_MASK = 0xffff;

    private org.nekit.ttproplus.gui.StreamOverlay overlay;
    private final java.util.Set<Integer> dismissed = new java.util.HashSet<>();
    private int selected;
    private boolean visible = true;
    private boolean autoShow;
    private int generation;

    public void attachPlayer(android.app.Activity activity) {
        overlay = new org.nekit.ttproplus.gui.StreamOverlay(activity, () -> {
            dismissed.add(selected);
            hidePlayer();
        });
    }

    public void setVisible(boolean value) {
        visible = value;
        autoShow = ProfileStore.settings(context)
                .getBoolean("stream_auto", true);
        if (!visible) {
            hidePlayer();
            invalidateFrames();
        } else {
            for (int i = 0; i < display_users.size(); i++) frameAvailable(display_users.keyAt(i));
        }
    }

    private void hidePlayer() {
        if (media_sessions.indexOfKey(selected) < 0) spare.remove(selected);
        playerFrame = null;
        selected = 0;
        if (overlay != null) overlay.hide();
    }

    public void enterPictureInPicture() {
        if (overlay != null && playerFrame != null) overlay.enter(false);
    }

    public void onPipChanged(boolean enabled) {
        if (overlay != null) overlay.onPipChanged(enabled);
    }

    public boolean collapsePlayer() {
        return overlay != null && overlay.back();
    }

    private void showPlayer(int id) {
        User user = display_users.get(id);
        if (user == null || overlay == null || !visible) return;
        hidePlayer();
        selected = id;
        dismissed.remove(id);
        overlay.show(Utils.getDisplayName(context, user));
        overlay.frame(media_sessions.get(id));
        if (id != WEBCAM_SESSION) updateUserBitmap(id);
    }

    private void frameAvailable(int id) {
        if (!visible) return;
        if (autoShow && selected == 0 && !dismissed.contains(id)) showPlayer(id);
        if (selected == id || media_sessions.indexOfKey(id) >= 0) updateUserBitmap(id);
    }

    private boolean localSession(int id) {
        if (ttservice == null || !visible) return false;
        if (display_users.get(id) == null) {
            User myself = ttservice.getUsers().get(ttservice.getTTInstance().getMyUserID());
            if (myself == null) return false;
            display_users.put(id, myself);
            notifyDataSetChanged();
        }
        return true;
    }

    public void cameraPreview(int width, int height, byte[] rgba) {
        if (!localSession(WEBCAM_SESSION)) return;
        if (autoShow && selected == 0 && !dismissed.contains(WEBCAM_SESSION)) showPlayer(WEBCAM_SESSION);
        boolean expanded = media_sessions.indexOfKey(WEBCAM_SESSION) >= 0;
        if (!expanded && selected != WEBCAM_SESSION) return;
        Bitmap image = spare.get(WEBCAM_SESSION);
        if (image == null || image.getWidth() != width || image.getHeight() != height)
            image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        image.copyPixelsFromBuffer(ByteBuffer.wrap(rgba));
        spare.put(WEBCAM_SESSION, expanded ? media_sessions.get(WEBCAM_SESSION) : playerFrame);
        if (expanded) {
            media_sessions.put(WEBCAM_SESSION, image);
            notifyDataSetChanged();
        }
        if (selected == WEBCAM_SESSION) {
            playerFrame = image;
            overlay.frame(image);
        }
    }

    private void endLocal(int id) {
        ended(id);
        display_users.remove(id);
        media_sessions.remove(id);
        notifyDataSetChanged();
    }

    public void endLocalCamera() {
        endLocal(WEBCAM_SESSION);
    }

    @Override
    public void onStreamMediaFile(dk.bearware.MediaFileInfo info) {
        switch (info.nStatus) {
            case dk.bearware.MediaFileStatus.MFS_CLOSED:
            case dk.bearware.MediaFileStatus.MFS_ERROR:
            case dk.bearware.MediaFileStatus.MFS_ABORTED:
            case dk.bearware.MediaFileStatus.MFS_FINISHED:
                endLocal(MEDIAFILE_SESSION);
        }
    }

    public void removeUser(int uid) {
        for (int kind : new int[]{DESKTOP_SESSION, WEBCAM_SESSION, MEDIAFILE_SESSION}) {
            int id = uid | kind;
            display_users.remove(id);
            media_sessions.remove(id);
            ended(id);
        }
        notifyDataSetChanged();
    }

    private void ended(int id) {
        if (extracting == id) generation++;
        if (selected == id) hidePlayer();
        dismissed.remove(id);
        updatequeue.remove((Integer)id);
        spare.remove(id);
    }

    private void invalidateFrames() {
        generation++;
        updatequeue.clear();
        spare.clear();
    }

    public void resetStreams() {
        hidePlayer();
        invalidateFrames();
        dismissed.clear();
        display_users.clear();
        media_sessions.clear();
        notifyDataSetChanged();
    }

    public void dispose() {
        if (ttservice != null) clearTeamTalkService(ttservice);
        imageExecutor.shutdownNow();
    }
    SparseArray<User> display_users = new SparseArray<>();
    SparseArray<Bitmap> media_sessions = new SparseArray<>();

    public MediaAdapter(Context context) {
        this.context = context;
        inflater = LayoutInflater.from(context);
    }

    public void setTeamTalkService(TeamTalkService service) {
        resetStreams();
        ttservice = service;

        service.getEventHandler().registerOnStreamMediaFile(this, true);
        service.getEventHandler().registerOnUserStateChange(this, true);
        service.getEventHandler().registerOnUserVideoCapture(this, true);
        service.getEventHandler().registerOnUserMediaFileVideo(this, true);
        service.getEventHandler().registerOnUserDesktopWindow(this, true);

        Vector<User> vecusers = Utils.getUsers(ttservice.getUsers());
        for(User user : vecusers) {
            if((user.uUserState & UserState.USERSTATE_DESKTOP) == UserState.USERSTATE_DESKTOP)
                display_users.put(user.nUserID | DESKTOP_SESSION, user);
            if((user.uUserState & UserState.USERSTATE_MEDIAFILE_VIDEO) == UserState.USERSTATE_MEDIAFILE_VIDEO)
                display_users.put(user.nUserID | MEDIAFILE_SESSION, user);
            if((user.uUserState & UserState.USERSTATE_VIDEOCAPTURE) == UserState.USERSTATE_VIDEOCAPTURE)
                display_users.put(user.nUserID | WEBCAM_SESSION, user);
        }
        if (visible && overlay != null) setVisible(true);
    }

    public void clearTeamTalkService(TeamTalkService service) {
        service.getEventHandler().unregisterListener(this);
        ttservice = null;
        resetStreams();
    }

    @Override
    public void onGroupCollapsed(int groupPosition) {
        int userid = (int) getGroupId(groupPosition);
        media_sessions.delete(userid);
        if (selected != userid) {
            spare.remove(userid);
            updatequeue.remove((Integer)userid);
        }
        super.onGroupCollapsed(groupPosition);
    }

    @Override
    public void onGroupExpanded(int groupPosition) {
        int userid = (int) getGroupId(groupPosition);
        String text = context.getResources()
                .getString(R.string.text_waitstream);
        Bitmap bmp = Utils.drawTextToBitmap(context, 300, 20, text);
        media_sessions.put(userid, bmp);
        updateUserBitmap(userid);
        super.onGroupExpanded(groupPosition);
    }

    @Override
    public Object getChild(int groupPosition, int childPosition) {
        return getGroup(groupPosition);
    }

    @Override
    public long getChildId(int groupPosition, int childPosition) {
        return getGroupId(groupPosition);
    }

    private static class ChildViewHolder {
        ImageView desktop;
    }

    private static class GroupViewHolder {
        TextView nickname;
        TextView wndinfo;
        ImageView img;
    }

    @Override
    public View getChildView(int groupPosition, int childPosition,
            boolean isLastChild, View convertView, ViewGroup parent) {
    	int userid = (int) getGroupId(groupPosition);
        ChildViewHolder holder;
        if (convertView == null || !(convertView.getTag() instanceof ChildViewHolder)) {
            convertView = inflater.inflate(R.layout.item_media, parent, false);
            holder = new ChildViewHolder();
            holder.desktop = convertView.findViewById(R.id.user_desktop_image);
            convertView.setTag(holder);
        } else {
            holder = (ChildViewHolder) convertView.getTag();
        }

        Bitmap bmp = media_sessions.get(userid);
        holder.desktop.setImageBitmap(bmp);
        holder.desktop.setOnClickListener(v -> showPlayer(userid));
        holder.desktop.setContentDescription(context.getString(R.string.stream_open));
        return convertView;
    }

    @Override
    public int getChildrenCount(int groupPosition) {
        return 1;
    }

    @Override
    public Object getGroup(int groupPosition) {
        return display_users.get((int) getGroupId(groupPosition));
    }

    @Override
    public int getGroupCount() {
        return display_users.size();
    }

    @Override
    public long getGroupId(int groupPosition) {
        return display_users.keyAt(groupPosition);
    }

    @Override
    public View getGroupView(int groupPosition, boolean isExpanded,
            View convertView, ViewGroup parent) {
        User user = (User) getGroup(groupPosition);
        int userid = (int) getGroupId(groupPosition);
        GroupViewHolder holder;

        if (convertView == null || !(convertView.getTag() instanceof GroupViewHolder)) {
            convertView = inflater.inflate(R.layout.item_media_user, parent, false);
            holder = new GroupViewHolder();
            holder.nickname = convertView.findViewById(R.id.media_nickname_textview);
            holder.wndinfo = convertView.findViewById(R.id.mediainfo_textview);
            holder.img = convertView.findViewById(R.id.mediaicon);
            convertView.setTag(holder);
        } else {
            holder = (GroupViewHolder) convertView.getTag();
        }

        String name = Utils.getDisplayName(context, user);
        holder.nickname.setText(name);
        int img_resource;
        switch(userid & ~USERID_MASK) {
        default :
        case DESKTOP_SESSION :
        	img_resource = R.drawable.board_blue;
        	holder.img.setContentDescription(context.getString(R.string.text_desktop_session));
        	break;
        case WEBCAM_SESSION :
        	img_resource = R.drawable.webcam_pink;
        	holder.img.setContentDescription(context.getString(R.string.text_webcam_session));
        	break;
        case MEDIAFILE_SESSION :
        	img_resource = R.drawable.camera_blue;
        	holder.img.setContentDescription(context.getString(R.string.text_mediafile_session));
        	break;
        }
        holder.img.setImageResource(img_resource);

        Bitmap bmp = media_sessions.get(userid);
        if (bmp != null) {
            holder.wndinfo.setText(String.format(Locale.ROOT, "%1$dx%2$d %3$d-bit", bmp.getWidth(),
                    bmp.getHeight(),
                    (bmp.getConfig() == Bitmap.Config.ARGB_8888) ? 32 : 0));
        } else {
            holder.wndinfo.setText("");
        }

        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public boolean isChildSelectable(int groupPosition, int childPosition) {
        return false;
    }

    private final LinkedList<Integer> updatequeue = new LinkedList<Integer>();
    private final java.util.concurrent.ExecutorService imageExecutor = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private boolean isUpdating = false;
    private int extracting;

    // Queue and bitmap ownership stay on the main thread. The worker writes only to a spare.
    private final SparseArray<Bitmap> spare = new SparseArray<>();

    public void updateUserBitmap(int id) {
        if (id == WEBCAM_SESSION || ttservice == null || imageExecutor.isShutdown()) return;
        if (!updatequeue.contains(id)) updatequeue.add(id);
        if (!isUpdating) scheduleNextImageExtract();
    }

    private void scheduleNextImageExtract() {
        isUpdating = false;
        extracting = 0;
        if (updatequeue.isEmpty() || imageExecutor.isShutdown()) return;
        int id = updatequeue.removeFirst();
        extracting = id;
        int epoch = generation;
        Bitmap target = spare.get(id);
        spare.remove(id);
        isUpdating = true;
        imageExecutor.execute(() -> {
            Bitmap result = null;
            try {
                result = extractUserBitmap(id, target);
            } catch (RuntimeException error) {
                Log.w(TAG, "Cannot read video frame", error);
            }
            Bitmap image = result;
            mainHandler.post(() -> {
                if (epoch == generation && image != null) {
                    if (media_sessions.indexOfKey(id) >= 0) {
                        spare.put(id, media_sessions.get(id));
                        media_sessions.put(id, image);
                        notifyDataSetChanged();
                    }
                    if (selected == id) {
                        if (media_sessions.indexOfKey(id) < 0) spare.put(id, playerFrame);
                        playerFrame = image;
                        overlay.frame(image);
                    }
                }
                scheduleNextImageExtract();
            });
        });
    }

    private Bitmap playerFrame;

    public Bitmap extractUserBitmap(int id, Bitmap previous) {
        TeamTalkService service = ttservice;
        if (service == null) return null;
        dk.bearware.TeamTalkBase client = service.getTTInstance();
        int uid = id & USERID_MASK;
        int width, height;
        byte[] pixels;
        if ((id & ~USERID_MASK) == DESKTOP_SESSION) {
            DesktopWindow window = client.acquireUserDesktopWindowEx(uid, BitmapFormat.BMP_RGB32);
            if (window == null || window.bmpFormat != BitmapFormat.BMP_RGB32) return null;
            width = window.nWidth;
            height = window.nHeight;
            pixels = window.frameBuffer;
        } else {
            boolean live = (id & ~USERID_MASK) == WEBCAM_SESSION;
            VideoFrame frame = live ? client.acquireUserVideoCaptureFrame(uid) : client.acquireUserMediaVideoFrame(uid);
            // Decode reference frames in order, drawing only the newest. Bound work per user.
            for (int i = 0; live && frame != null && i < 2; i++) {
                VideoFrame newer = client.acquireUserVideoCaptureFrame(uid);
                if (newer == null) break;
                frame = newer;
            }
            if (frame == null) return null;
            width = frame.nWidth;
            height = frame.nHeight;
            pixels = frame.frameBuffer;
        }
        long count = (long) width * height;
        if (width <= 0 || height <= 0 || count > 3840L * 2160 || pixels == null
                || pixels.length < count * 4) return null;
        if (previous == null || previous.getWidth() != width || previous.getHeight() != height
                || !previous.isMutable() || previous.getConfig() != Bitmap.Config.ARGB_8888)
            previous = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        // The VP8 decoder returns BGRA. Android ARGB_8888 stores RGBA bytes.
        if ((id & ~USERID_MASK) != DESKTOP_SESSION) {
            org.nekit.ttproplus.utils.VideoPixels.bgraToRgba(pixels, (int) count);
        }
        previous.setHasAlpha(false);
        previous.copyPixelsFromBuffer(ByteBuffer.wrap(pixels));
        return previous;
    }

	@Override
	public void onUserStateChange(User user) {
		int ms_size = media_sessions.size();
		int du_size = display_users.size();
		
		//desktop session
		int userid = user.nUserID | DESKTOP_SESSION;
		if((user.uUserState & UserState.USERSTATE_DESKTOP) == 0) {
			ended(userid);
			display_users.remove(userid);
			media_sessions.remove(userid);
		}
		else if(display_users.get(userid) == null) {
			display_users.put(userid, user);
		}
		
		//media file session
		userid = user.nUserID | MEDIAFILE_SESSION;
		if((user.uUserState & UserState.USERSTATE_MEDIAFILE_VIDEO) == 0) {
			ended(userid);
			display_users.remove(userid);
			media_sessions.remove(userid);
		}
		else if(display_users.get(userid) == null) {
			display_users.put(userid, user);
		}
		
		//vidcap session
		userid = user.nUserID | WEBCAM_SESSION;
		if((user.uUserState & UserState.USERSTATE_VIDEOCAPTURE) == 0) {
			ended(userid);
			display_users.remove(userid);
			media_sessions.remove(userid);
			Log.d(TAG, "Remove webcam session #" + user.nUserID);
		}
		else if(display_users.get(userid) == null) {
			display_users.put(userid, user);
		}
		
		
		if(ms_size != media_sessions.size() || du_size != display_users.size())
			notifyDataSetChanged();
	}

	@Override
	public void onUserVideoCapture(int nUserID, int nStreamID) {
		int session_id = nUserID | WEBCAM_SESSION;
        frameAvailable(session_id);
	}

	@Override
	public void onUserMediaFileVideo(int nUserID, int nStreamID) {
		if (nUserID == 0 && !localSession(MEDIAFILE_SESSION)) return;
        int session_id = nUserID | MEDIAFILE_SESSION;
        frameAvailable(session_id);
	}

	@Override
	public void onUserDesktopWindow(int nUserID, int nStreamID) {
		int session_id = nUserID | DESKTOP_SESSION;
        frameAvailable(session_id);
	}

}
