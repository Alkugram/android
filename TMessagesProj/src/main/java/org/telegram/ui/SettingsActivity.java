package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.replaceSingleTag;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.PremiumPreviewFragment.applyNewSpan;
import static org.telegram.ui.PremiumPreviewFragment.applyNewSpanTimed;
import static org.telegram.ui.Stars.StarGiftSheet.replaceUnderstood;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ConfigurationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.collection.LongSparseArray;
import androidx.core.graphics.Insets;
import androidx.core.math.MathUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.PhoneFormat.PhoneFormat;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.AuthTokensHelper;
import org.telegram.messenger.BirthdayController;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.ChatThemeController;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.SharedPrefsHelper;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Wallet.GramWallet;
import org.telegram.ui.Wallet.GramWalletStaking;
import org.telegram.ui.Wallet.WalletActivity;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.DialogObject;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.Stars.StarGiftPatterns;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.SettingsSearchCell;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FloatingDebug.FloatingDebugController;
import org.telegram.ui.Components.HintsController;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.ImageUpdater;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.Paint.PersistColorPalette;
import org.telegram.ui.Gifts.GiftRecipientSheet;
import org.telegram.ui.Gifts.ResaleGiftsFragment;
import org.telegram.ui.Components.ProfileGooeyView;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Components.SizeNotifierFrameLayout;
import org.telegram.ui.Components.TextHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.voip.VoIPHelper;
import org.telegram.ui.Stars.StarsController;
import org.telegram.ui.Stars.StarsIntroActivity;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;
import org.telegram.ui.Stories.recorder.DualCameraView;
import org.telegram.ui.TON.TONIntroActivity;
import org.telegram.ui.bots.BotBiometry;
import org.telegram.ui.bots.BotDownloads;
import org.telegram.ui.QrShare.QrShareActivity;
import org.telegram.ui.bots.BotLocation;
import org.telegram.ui.bots.BotWebViewSheet;
import org.telegram.ui.bots.SetupEmojiStatusSheet;

import java.io.File;
import java.util.ArrayList;
import java.util.Map;
import java.util.List;
import java.util.HashMap;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;

import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;
import java.util.HashSet;

public class SettingsActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate, ImageUpdater.ImageUpdaterDelegate, MainTabsActivity.TabFragmentDelegate, FactorAnimator.Target, org.telegram.ui.AlkuGram.AlkuGramSkinPage.Screen {

    private static final int ANIMATOR_ID_SEARCH_PAGE_VISIBLE = 0;

    private final BoolAnimator animatorSearchPageVisible = new BoolAnimator(ANIMATOR_ID_SEARCH_PAGE_VISIBLE,
            this, CubicBezierInterpolator.EASE_OUT_QUINT, 350);

    private SizeNotifierFrameLayout contentView;
    private UniversalRecyclerView listView;

    private ActionBarMenuItem searchItem, otherItem;
    private String query;
    private ProfileActivity.SearchAdapter search;

    private ImageUpdater imageUpdater;
    private AnimatorSet avatarAnimation;
    private RadialProgressView avatarProgressView;
    private TLRPC.FileLocation avatar;
    private TLRPC.FileLocation avatarBig;
    private ImageLocation uploadingImageLocation;

    private FrameLayout topView;
    /** AlkuGram "Дизайн iOS": profile cover header with QR / Edit buttons and the iOS list structure. */
    private boolean alkuIos = org.telegram.messenger.AlkuGramConfig.iosHeader();
    /** A skin has its own page for this screen: the iOS header takes the exact sizes of the iPhone app. Set with the view. */
    private boolean skinned;
    private AlkuIosHeaderView alkuHeader;
    private FrameLayout alkuQrButton;
    private TextView alkuEditButton;
    private ImageView alkuQrIcon;
    private org.telegram.ui.ActionBar.SimpleTextView alkuNameView;
    /** The name in the bar once the header is scrolled away: two lines and the status, as in the header. */
    private org.telegram.ui.ActionBar.SimpleTextView alkuBarNameView;
    private AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable alkuBarStatusDrawable;
    private org.telegram.ui.Stars.ProfileGiftsView alkuGiftsView;
    /** The near half of the gifts' orbit, above the floating avatar; null with flat gifts. */
    private org.telegram.ui.AlkuGram.AlkuGramProfileGiftOrbitView alkuGiftsFront;
    /** iPhone: a profile colour or a collectible status tints the whole page. Active only over the skin's page. */
    private org.telegram.ui.AlkuGram.AlkuGramProfileBackdrop alkuBackdrop;
    private org.telegram.utils.glass.source.GlassSourceColor alkuFadeColor;
    private org.telegram.ui.Components.StarRatingView alkuRatingView;
    private AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable alkuStatusDrawable, alkuBotVerificationDrawable;
    private Drawable alkuVerifiedDrawable;
    private FrameLayout avatarContainer;
    private FrameLayout avatarTouchView;
    private ProfileGooeyView avatarGooey;
    private AvatarDrawable avatarDrawable;
    private BackupImageView avatarView;
    private FrameLayout cameraButton;
    private FrameLayout cameraBackground;
    private ImageView cameraImageView;
    private TextView titleView;
    private TextView subtitleView;
    private TextView versionView;
    public boolean hasMainTabs;

    private View navigationBar;
    private View actionBarFadeView;

    private int versionViewPressCount = 0;

    public SettingsActivity() {
        this(null);
    }

    public SettingsActivity(Bundle args) {
        super(args);
    }

    private NotificationCenter.ObserversGroup observersGroup;

    @Override
    public boolean onFragmentCreate() {
        if (observersGroup != null) {
            observersGroup.removeAllObservers();
            observersGroup = null;
        }

        observersGroup = getNotificationCenter()
            .createObserversGroup(this)
            .add(NotificationCenter.updateInterfaces)
            .add(NotificationCenter.starBalanceUpdated)
            .add(NotificationCenter.walletUpdate)
            .add(NotificationCenter.walletStakingUpdate)
            .add(NotificationCenter.newSuggestionsAvailable)
            .add(NotificationCenter.appConfigUpdated);

        org.telegram.ui.AlkuGram.AlkuGramSkins.addListener(skinListener);

        if (arguments != null) {
            hasMainTabs = arguments.getBoolean("hasMainTabs", false);
        }

        additionNavigationBarHeight = hasMainTabs ? dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS) : 0;
        return super.onFragmentCreate();
    }

    private boolean ignoreClearViews;
    @Override
    public void clearViews() {
        if (ignoreClearViews) return;
        super.clearViews();
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        skinned = skinToShow(context) != null;
        alkuIos = org.telegram.messenger.AlkuGramConfig.iosHeader() || skinned;
        alkuGiftsFront = null;
        alkuBarNameView = null;
        alkuFadeColor = null;
        skinNoticeCell = null;
        if (alkuCreateBackdrop() != null) {
            // before the glass is made: it takes the page's colour once
            alkuBackdrop.setEdge(alkuBackdropEdge(alkuPeerColor(org.telegram.messenger.AlkuGramLarp.apply(currentAccount, getUserConfig().getCurrentUser()))));
        }
        contentView = new SizeNotifierFrameLayout(context) {
            private final int touchSlop = android.view.ViewConfiguration.get(context).getScaledTouchSlop();
            private boolean maybeSpin, spinning;
            private float downX, downY;

            // a sideways drag beside the avatar spins the gifts; everything else stays with the page
            @Override
            public boolean onInterceptTouchEvent(MotionEvent ev) {
                if (alkuGiftsFront != null) {
                    if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        spinning = false;
                        maybeSpin = alkuGiftsFront.canSpinFrom(ev);
                        downX = ev.getX();
                        downY = ev.getY();
                    } else if (ev.getActionMasked() == MotionEvent.ACTION_MOVE && maybeSpin) {
                        final float dx = Math.abs(ev.getX() - downX), dy = Math.abs(ev.getY() - downY);
                        if (dx >= touchSlop || dy >= touchSlop) {
                            maybeSpin = false;
                            if (dx > dy * 1.2f && alkuGiftsFront.startSpin(ev)) {
                                spinning = true;
                                return true;
                            }
                        }
                    }
                }
                return super.onInterceptTouchEvent(ev);
            }

            @Override
            public boolean onTouchEvent(MotionEvent ev) {
                if (spinning && alkuGiftsFront != null) {
                    alkuGiftsFront.onTouchEvent(ev);
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP || ev.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        spinning = false;
                    }
                    return true;
                }
                return super.onTouchEvent(ev);
            }

            @Override
            protected void dispatchDraw(Canvas canvas) {
                // the place of the avatar in the list also changes without scroll: item animations, adapter updates
                updateAvatarHide();
                super.dispatchDraw(canvas);
                glassEngine.invalidate();
                if (!hasMainTabs) {
                    AndroidUtilities.drawNavigationBarProtection(canvas, this, getThemedColor(Theme.key_windowBackgroundWhite), navigationBarHeight);
                }
            }

            @Override
            public void updateColors() {
                try {
                    alkuUpdateBackdrop();
                    super.updateColors();
                    SettingsActivity.this.updateColors();
                    if (skinPage != null) {
                        skinPage.updateTheme();
                        skinPage.refresh();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        };

        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        leftButtonIsBack = true; // the view may be rebuilt (theme, language): checkUi_menuItems swaps it to QR again
        simpleActionBar.setTitle(getString(R.string.Settings));
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    if (hasMainTabs) {
                        // no back on the main tab: the left button opens the QR code (with the search open, the action bar closes it instead)
                        final Bundle args = new Bundle();
                        args.putLong("user_id", getUserConfig().getClientUserId());
                        args.putBoolean(QrShareActivity.ARG_IMMEDIATE, true);
                        presentFragment(new QrShareActivity(args));
                    } else {
                        finishFragment();
                    }
                } else if (id == 2) {
                    presentSettingFragment(new LogoutActivity());
                }
            }
        });
        simpleActionBar.setBackground(null);

        final SimpleActionBarMenu menu = simpleActionBar.createMenu();
        searchItem = menu.addItem(0, R.drawable.outline_header_search, resourceProvider).setIsSearchField(true).setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {

            @Override
            public void onSearchCollapse() {
                animatorSearchPageVisible.setValue(false, true);
                applySkinVisible();
                updateActionBarVisible();
                listView.adapter.update(false);
            }

            @Override
            public void onSearchExpand() {
                animatorSearchPageVisible.setValue(true, true);
                applySkinVisible();
                search.search(query = "");
                updateActionBarVisible();
                listView.adapter.update(false);
            }

            @Override
            public void onTextChanged(EditText editText) {
                search.search(query = editText.getText().toString());
            }
        });
        searchItem.setSearchFieldHint(getString(R.string.Search));

        otherItem = menu.addItem(1, R.drawable.ic_ab_other);
        otherItem.setContentDescription(getString(R.string.AccDescrMoreOptions));
        otherItem.addSubItem(2, R.drawable.msg_leave, getString(R.string.LogOut));

        search = new ProfileActivity.SearchAdapter(this, context) {
            @Override
            public void notifyDataSetChanged() {
                listView.adapter.update(true);
            }
        };
        search.loadFaqWebPage();

        listView = new UniversalRecyclerView(this, this::fillItems, this::onClick, this::onLongClick);
        listView.setCaptureSectionsDecoratorAllowed(true);
        listView.adapter.setApplyBackground(false);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        BaseFragmentSimpleGlass.setListViewParams(listView, 0, 0, dp(12), additionNavigationBarHeight);
        if (alkuIos) listView.setPadding(listView.getPaddingLeft(), 0, listView.getPaddingRight(), listView.getPaddingBottom()); // AlkuGram iOS: the header is in the list
        listView.setClipToPadding(false);
        listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                updateActionBarVisible();
                updateAvatarHide();
                if (listView.scrollingByUser) {
                    AndroidUtilities.hideKeyboard(fragmentView);
                }
            }

            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    snapAvatarHide();
                }
            }
        });
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));

        actionBarFadeView = new View(context);
        if (skinned && alkuBackdrop != null) {
            // a colour source of its own: the shared one changes only with the theme, this one also with the tint and the search
            alkuFadeColor = glassEngine.createThemedColorSource(() -> getThemedColor(Theme.key_windowBackgroundGray));
            final org.telegram.utils.glass.GlassCaptureSourceCanvas capture = getBaseSimpleGlass().getCaptureSourceCanvas();
            final org.telegram.utils.glass.source.GlassSource blurred;
            if (capture != null) {
                blurred = capture.getSource(org.telegram.utils.glass.GlassCaptureSourceCanvas.SourceIndex.BLURRED);
            } else {
                blurred = org.telegram.utils.glass.source.GlassSourceEmpty.INSTANCE;
            }
            actionBarFadeView.setBackground(BaseFragmentSimpleGlass.createActionBarFadeDrawable(glassEngine, blurred, alkuFadeColor, actionBarFadeView));
        } else {
            actionBarFadeView.setBackground(getBaseSimpleGlass().createActionBarFadeDrawable(actionBarFadeView));
        }
        contentView.addView(actionBarFadeView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.TOP));
        contentView.addView(simpleActionBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.FILL_HORIZONTAL | Gravity.TOP));

        imageUpdater = new ImageUpdater(true, ImageUpdater.FOR_TYPE_USER, true);
        imageUpdater.setOpenWithFrontfaceCamera(true);
        imageUpdater.parentFragment = this;
        imageUpdater.setDelegate(this);

        topView = alkuIos ? (alkuHeader = new AlkuIosHeaderView(context)) : new FrameLayout(context);
        // the list looks one level into an item for a clickable child; without it the list takes the tap as its own
        // and the avatar's click below gets lost every other time
        topView.setClickable(true);

        // the avatar is drawn above the list, where it can hide into the camera cutout as in the profile;
        // this view in the list takes its touches, its place and its press scale
        avatarTouchView = new FrameLayout(context) {
            @Override
            public void setScaleX(float scaleX) {
                super.setScaleX(scaleX);
                updateAvatarHide();
            }
        };
        topView.addView(avatarTouchView, LayoutHelper.createFrame(120, 120, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 23 - 12, 0, 0));
        avatarTouchView.setOnClickListener(v -> {
            TLGen_User user = MessagesController.getInstance(currentAccount).getUser(UserConfig.getInstance(currentAccount).getClientUserId());
            if (user == null) {
                user = UserConfig.getInstance(currentAccount).getCurrentUser();
            }
            if (user == null) {
                return;
            }
            imageUpdater.openMenu(user.photo != null && user.photo.photo_big != null && !(user.photo instanceof TLRPC.TL_userProfilePhotoEmpty), () -> {
                MessagesController.getInstance(currentAccount).deleteUserPhoto(null);
            }, dialog -> {

            }, 0);
        });
        ScaleStateListAnimator.apply(avatarTouchView);
        topView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateAvatarHide());

        avatarGooey = new ProfileGooeyView(context) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                return false;
            }
        };
        avatarContainer = new FrameLayout(context);
        avatarContainer.setPivotX(0);
        avatarContainer.setPivotY(0);
        avatarGooey.addView(avatarContainer, LayoutHelper.createFrame(avatarSizeDp(), avatarSizeDp(), Gravity.TOP | Gravity.LEFT));
        contentView.addView(avatarGooey, contentView.indexOfChild(listView) + 1, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        avatarDrawable = new AvatarDrawable();
        avatarView = new BackupImageView(context);
        avatarView.setRoundRadius(dp(90));
        avatarContainer.addView(avatarView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        avatarProgressView = new RadialProgressView(context) {
            private Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            {
                paint.setColor(0x55000000);
            }

            @Override
            protected void onDraw(Canvas canvas) {
                if (avatarView != null && avatarView.getImageReceiver().hasNotThumb()) {
                    paint.setAlpha((int) (0x55 * avatarView.getImageReceiver().getCurrentAlpha()));
                    canvas.drawCircle(getMeasuredWidth() / 2.0f, getMeasuredHeight() / 2.0f, getMeasuredWidth() / 2.0f, paint);
                }
                super.onDraw(canvas);
            }
        };
        avatarProgressView.setSize(AndroidUtilities.dp(26));
        avatarProgressView.setProgressColor(0xffffffff);
        avatarProgressView.setNoProgress(false);
        avatarContainer.addView(avatarProgressView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        showAvatarProgress(false, false);

        cameraButton = new FrameLayout(context);
        ThemeBind.fillBackground(cameraButton, Theme.createCircleDrawable(dp(32), getThemedColor(Theme.key_windowBackgroundGray)), ThemeBind.of(Theme.key_windowBackgroundGray), getResourceProvider());
        cameraButton.setPadding(dp(2), dp(2), dp(2), dp(2));
        cameraBackground = new FrameLayout(context);
        ThemeBind.fillBackground(cameraBackground, Theme.createCircleDrawable(dp(30), getThemedColor(Theme.key_featuredStickers_addButton)), ThemeBind.of(Theme.key_featuredStickers_addButton), getResourceProvider());
        cameraImageView = new ImageView(context);
        cameraImageView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        cameraImageView.setImageResource(R.drawable.filled_premium_camera);
        cameraBackground.addView(cameraImageView, LayoutHelper.createFrame(22, 22, Gravity.CENTER));
        cameraButton.addView(cameraBackground, LayoutHelper.createFrame(30, 30));
        // over the avatar, so it scales and hides with it; its touches go to the place of the avatar in the list
        // over the avatar layer, not in it: the goo is made of the avatar only. It follows the avatar
        // (at its bottom right, past its edge), its touches go to the place of the avatar in the list
        cameraButton.setPivotX(0);
        cameraButton.setPivotY(0);
        contentView.addView(cameraButton, contentView.indexOfChild(avatarGooey) + 1, LayoutHelper.createFrame(34, 34, Gravity.LEFT | Gravity.TOP));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        titleView.setSingleLine();
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        topView.addView(titleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 16, 138.333f - 12, 16, 0));

        subtitleView = new TextView(context);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        subtitleView.setGravity(Gravity.CENTER);
        subtitleView.setSingleLine();
        subtitleView.setEllipsize(TextUtils.TruncateAt.END);
        topView.addView(subtitleView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, 168 - 12, 0, 0));

        versionView = new TextView(context);
        versionView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        ThemeBind.textColor(versionView, Theme.key_windowBackgroundWhiteGrayText4, getResourceProvider());
        versionView.setPadding(dp(21), dp(10), dp(21), dp(10));
        versionView.setGravity(Gravity.CENTER);
        ThemeBind.selectorBackground(versionView, Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL), null, ThemeBind.of(Theme.key_listSelector), getResourceProvider());
        versionView.setOnClickListener(v -> {
            versionViewPressCount++;
            if (versionViewPressCount < 2 && !BuildVars.DEBUG_PRIVATE_VERSION) {
                try {
                    Toast.makeText(getParentActivity(), getString(R.string.DebugMenuLongPress), Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    FileLog.e(e);
                }
                return;
            }
            presentFragment(new DebugSettingsActivity());
        });

        if (alkuIos) {
            alkuSetupIosHeader(context);
        } else {
            alkuSetupGifts(context);
            alkuGiftsFront.setGiftsOnly(cameraButton, searchItem, otherItem);
            topView.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> alkuGiftsView.setBounds(0, r - l, 0, false, b - t));
        }

        navigationBar = new View(context);
//        fragmentView.addView(navigationBar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL));

        updateActionBarVisible(true, false);
        listView.adapter.update(false);
        skinPage = null; // it belonged to the previous view
        updateSkin();
        setInfo();
        updateColors();
        checkUi_menuItems();

        simpleActionBar.setBackground(null);
        updateActionBarFadeHeight(mSystemInsets.top);
        updateActionBarVisible(true, false);

        ViewCompat.setOnApplyWindowInsetsListener(contentView, this::onApplyWindowInsets);
        return fragmentView = contentView;
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        org.telegram.ui.AlkuGram.AlkuGramSkins.removeListener(skinListener);
        if (observersGroup != null) {
            observersGroup.removeAllObservers();
            observersGroup = null;
        }
        if (alkuIos) {
            getNotificationCenter().removeObserver(this, NotificationCenter.userInfoDidLoad);
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (fragmentView == null) {
            // the views were dropped (a new skin, theme or language): createView reads everything again
            return;
        }
        if (id == NotificationCenter.starBalanceUpdated) {
            setInfo();
            if (listView != null) {
                listView.adapter.update(true);
            }
        } else if (id == NotificationCenter.updateInterfaces || id == NotificationCenter.userInfoDidLoad) {
            setInfo();
        } else if (id == NotificationCenter.walletUpdate || id == NotificationCenter.walletStakingUpdate) {
            if (id == NotificationCenter.walletUpdate && !isPaused) {
                GramWalletStaking.getInstance(currentAccount).load(false);
            }
            if (listView != null) {
                listView.adapter.update(true);
            }
        } else if (id == NotificationCenter.newSuggestionsAvailable || id == NotificationCenter.appConfigUpdated) {
            if (listView != null) {
                listView.adapter.update(true);
            }
        }
    }

    public void setInfo() {
        setInfo(getUserConfig().getCurrentUser());
    }

    public void setInfo(TLGen_User user) {
        if (avatarView == null || simpleActionBar == null) return;
        user = org.telegram.messenger.AlkuGramLarp.apply(currentAccount, user); // AlkuGram: LARP in the settings header
        if (avatarUploadingRequest != -1) return;

        avatarDrawable.setInfo(user);
        avatarView.setForUserOrChat(user, avatarDrawable);
        titleView.setText(UserObject.getUserName(user));
        final StringBuilder sb = new StringBuilder();
        if (user != null && !TextUtils.isEmpty(user.phone)) {
            sb.append(PhoneFormat.getInstance().format("+" + user.phone));
        }
        final String username = UserObject.getPublicUsername(user);
        if (username != null) {
            sb.append(sb.length() > 0 ? " • @" : "@").append(username);
        }
        subtitleView.setText(sb);
        alkuUpdateBadge(user);

        versionView.setText(getVersionName());
        if (alkuHeader != null) {
            alkuHeader.setUser(user);
        }
        if (skinned) {
            // iPhone: the name moves to the bar, on two lines if it needs them (alkuBarNameView)
            simpleActionBar.setTitle("");
        }
        refreshSkin();
    }


    private int lastNavigationBarColor;

    public void updateColors() {
        titleView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        subtitleView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
        if (alkuHeader != null) {
            alkuHeader.updateTextColors();
        }
        if (skinned && alkuBackdrop != null) {
            // the bar's glass stays plain, so do its icons
            simpleActionBar.setItemsColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, getResourceProvider()), false);
        }
        searchItem.updateColor();

        final int navigationBarColor = getThemedColor(Theme.key_windowBackgroundWhite);
        if (navigationBar.getBackground() == null || navigationBarColor != lastNavigationBarColor) {
            lastNavigationBarColor = navigationBarColor;
            navigationBar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] { Theme.multAlpha(navigationBarColor, 0.0f), navigationBarColor }));
        }

        listView.invalidate();
    }

    private boolean actionBarVisible;
    private ValueAnimator actionBarVisibleAnimator;
    private float top() {
        if (listView.getChildCount() > 0) {
            final View firstChild = listView.getChildAt(0);
            if (listView.getChildAdapterPosition(firstChild) > 0)
                return 0;
            return Math.max(0, firstChild.getY() + firstChild.getHeight());
        }
        return 0;
    }
    private void updateActionBarVisible() {
        updateActionBarVisible(false, true);
    }
    private void updateActionBarVisible(boolean force, boolean animated) {
        final boolean visible;
        if (searchItem.isSearchFieldVisible2()) {
            visible = true;
        } else if (skinPage != null) {
            visible = skinPage.scrollY() > dp(alkuHeaderHeightDp() - 60) - simpleActionBar.getHeight();
        } else if (listView.getChildCount() > 0) {
            final View firstChild = listView.getChildAt(0);
            visible = (
                listView.getChildAdapterPosition(firstChild) > 0 ||
                firstChild.getY() + firstChild.getHeight() < simpleActionBar.getHeight()
            );
        } else {
            visible = false;
        }
        if (actionBarVisible == visible && !force) return;

        actionBarVisible = visible;
        // iOS header: while the bar is hidden, its QR / Edit buttons under it must get the touches.
        simpleActionBar.alkuPassTouches = (alkuIos || skinPage != null) && !visible;
        if (actionBarVisibleAnimator != null) {
            actionBarVisibleAnimator.cancel();
            actionBarVisibleAnimator = null;
        }
        if (!animated) {
            setActionBarVisibilityFactor(visible ? 1f : 0f);
        } else {
            actionBarVisibleAnimator = ValueAnimator.ofFloat(simpleActionBar.getTitlesAlpha(), visible ? 1.0f : 0.0f);
            actionBarVisibleAnimator.addUpdateListener(a -> {
                final float t = (float) a.getAnimatedValue();
                setActionBarVisibilityFactor(t);
            });
            actionBarVisibleAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            actionBarVisibleAnimator.setDuration(420);
            actionBarVisibleAnimator.start();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        GramWalletStaking.getInstance(currentAccount).load(false);
        if (alkuGiftsView != null) {
            alkuGiftsView.setOrbitPaused(false);
        }
        updateSkin();
        if (listView.adapter != null) {
            listView.adapter.update(false);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (alkuGiftsView != null) {
            alkuGiftsView.setOrbitPaused(true); // another tab or screen
        }
    }

    private void alkuUpdateBarName(float factor) {
        if (alkuBarNameView != null) {
            alkuBarNameView.setAlpha(factor);
            alkuBarNameView.setVisibility(factor > 0 && !animatorSearchPageVisible.getValue() ? View.VISIBLE : View.INVISIBLE);
        }
    }

    private void setActionBarVisibilityFactor(float factor) {
        simpleActionBar.setTitlesAlpha(factor);
        alkuUpdateBarName(factor);
        if (actionBarFadeView != null) {
            actionBarFadeView.setAlpha(factor);
        }
    }

    /**
     * Moves the avatar after its place in the list and hides it into the camera cutout while the list
     * scrolls it up, as the profile does with its collapsing header.
     */
    private void updateAvatarHide() {
        if (avatarGooey == null || avatarContainer == null) {
            return;
        }
        float y = avatarTouchView.getHeight() / 2f;
        float alpha = 1f;
        View view = avatarTouchView;
        while (view != null && view != fragmentView && view.getParent() instanceof View) {
            y += view.getY();
            alpha *= view.getAlpha();
            view = (View) view.getParent();
        }
        if (view != fragmentView || !avatarTouchView.isAttachedToWindow() || avatarTouchView.getHeight() == 0) {
            alkuUpdateGifts(0f, 0f);
            if (avatarHideShown != 0) {
                avatarHideShown = 0;
                avatarGooey.setHideProgress(1f);
                cameraButton.setAlpha(0f);
            }
            return;
        }
        // the center of the avatar: with the list at its top, and in the cutout
        final float shownY = skinPage != null ? y + skinPage.scrollY() : y - getListItemTop(topView) + listView.getPaddingTop();
        final float hiddenY = avatarGooey.getHiddenAvatarCenterY(-dp(16));
        // the avatar goes with the list, it must not run into the name below it
        final float shown = MathUtils.clamp((y - hiddenY) / Math.max(1, shownY - hiddenY), 0f, 1f);
        final float centerY = Math.max(y, hiddenY);
        avatarListY = y;
        avatarShownY = shownY;
        avatarHiddenY = hiddenY;
        alkuUpdateGifts(shown, alpha);

        final float size = dp(avatarSizeDp());
        final float scale = AndroidUtilities.lerp(dp(avatarGooey.getHiddenAvatarSizeDp()), size, shown) / size * avatarTouchView.getScaleX();
        final float translationX = avatarGooey.getWidth() / 2f - size * scale / 2f;
        if (centerY == avatarHideCenterY && scale == avatarHideScale && shown == avatarHideShown && alpha == avatarGooey.getAlpha() && translationX == avatarContainer.getTranslationX()) {
            return; // called on each draw: no invalidation without changes
        }
        avatarHideCenterY = centerY;
        avatarHideScale = scale;
        avatarHideShown = shown;
        avatarGooey.setAlpha(alpha);
        avatarContainer.setScaleX(scale);
        avatarContainer.setScaleY(scale);
        avatarContainer.setTranslationX(translationX);
        avatarContainer.setTranslationY(centerY - size * scale / 2f);
        cameraButton.setAlpha(alpha * MathUtils.clamp(AndroidUtilities.ilerp(shown, 0.75f, 1f), 0f, 1f));
        cameraButton.setScaleX(scale);
        cameraButton.setScaleY(scale);
        cameraButton.setTranslationX(translationX + dp(60) * scale);
        cameraButton.setTranslationY(centerY - size * scale / 2f + dp(60) * scale);
        avatarGooey.setHideProgress(1f - shown);
    }

    /** The gifts go round the floating avatar and into it as it hides. Called on each draw: changes nothing at rest. */
    private void alkuUpdateGifts(float shown, float alpha) {
        if (alkuGiftsFront == null) {
            return;
        }
        final boolean visible = shown > 0 && alpha > 0 && !animatorSearchPageVisible.getValue();
        if (visible) {
            float top = 0;
            View view = topView;
            while (view != null && view != fragmentView) {
                top += view.getY();
                view = view.getParent() instanceof View ? (View) view.getParent() : null;
            }
            alkuGiftsView.setOrbitPlace(top, top + topView.getHeight() - (skinned || !alkuIos ? 0 : dp(18)));
            alkuGiftsFront.setAlpha(alpha);
        }
        alkuGiftsView.setCollapseProgress(shown, false);
        final int visibility = visible ? View.VISIBLE : View.INVISIBLE;
        if (alkuGiftsFront.getVisibility() != visibility) {
            alkuGiftsFront.setVisibility(visibility);
        }
    }

    private float avatarHideCenterY, avatarHideScale, avatarHideShown = -1;
    /** The center of the avatar in the list, at the top of the list and in the cutout, from the last update. */
    private float avatarListY, avatarShownY, avatarHiddenY;

    /** The list does not stop with the avatar half hidden: it scrolls on to the shown or the hidden avatar. */
    private void snapAvatarHide() {
        if (avatarGooey == null || searchItem != null && searchItem.isSearchFieldVisible2() || avatarHideShown <= 0 || avatarHideShown >= 1) {
            return;
        }
        if (avatarHideShown >= 0.5f) {
            listView.smoothScrollBy(0, (int) -(avatarShownY - avatarListY), CubicBezierInterpolator.EASE_OUT_QUINT);
        } else {
            listView.smoothScrollBy(0, (int) Math.ceil(avatarListY - avatarHiddenY), CubicBezierInterpolator.EASE_OUT_QUINT);
        }
    }

    /** Top of the list item holding {@code view}, in the list. */
    private float getListItemTop(View view) {
        float top = 0;
        while (view != null && view != listView && view.getParent() instanceof View) {
            top += view.getY();
            view = (View) view.getParent();
        }
        return top;
    }

    private void updateActionBarFadeHeight(int insetTop) {
        if (actionBarFadeView == null) return;
        int height = insetTop + ActionBar.getCurrentActionBarHeight();
        ViewGroup.LayoutParams params = actionBarFadeView.getLayoutParams();
        if (params.height != height) {
            params.height = height;
            actionBarFadeView.setLayoutParams(params);
        }
    }

    private ArrayList<Integer> accountNumbers = new ArrayList<>();
    private void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        if (searchItem.isSearchFieldVisible2()) {
            items.add(UItem.asSpace(ActionBar.getCurrentActionBarHeight() + (alkuIos ? AndroidUtilities.statusBarHeight + dp(12) : 0)));
            search.fillItems(items);
            return;
        }

        if (skinPage != null) {
            items.add(UItem.asSpace(dp(alkuHeaderHeightDp()))); // the header is in the page
        } else {
            items.add(UItem.asCustomShadow(topView, alkuIos ? alkuHeaderHeightDp() : 200 - 12));
        }
        fillContent(items, alkuIos);
        refreshSkin();
    }

    /** Everything under the header: the iOS structure or Telegram's own. */
    private void fillContent(ArrayList<UItem> items, boolean ios) {
        accountNumbers.clear();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated() && currentAccount != a) {
                accountNumbers.add(a);
            }
        }
        org.telegram.messenger.AlkuGramAccountOrder.sort(accountNumbers); // AlkuGram: the user's account order

        final Set<String> suggestions = getMessagesController().pendingSuggestions;
        if (suggestions.contains("PREMIUM_GRACE")) {
            items.add(SuggestionCell.Factory.of(
                getString(R.string.GraceSuggestionTitle),
                getString(R.string.GraceSuggestionMessage),
                null, null,
                getString(R.string.GraceSuggestionButton), v -> {
                    Browser.openUrl(getContext(), getMessagesController().config.premiumManageSubscriptionUrl.get());
                    getMessagesController().removeSuggestion(0, "PREMIUM_GRACE");
                }
            ));
            items.add(UItem.asShadow(null));
        } else if (suggestions.contains("VALIDATE_PHONE_NUMBER") && getUserConfig().getCurrentUser() != null) {
            items.add(SuggestionCell.Factory.of(
                formatString(R.string.CheckPhoneNumber, PhoneFormat.getInstance().format("+" + getUserConfig().getCurrentUser().phone)),
                replaceSingleTag(getString(R.string.CheckPhoneNumberInfo), () -> {
                    Browser.openUrl(getContext(), getString(R.string.CheckPhoneNumberLearnMoreUrl));
                }),
                getString(R.string.CheckPhoneNumberNo), v -> {
                    presentFragment(new ActionIntroActivity(ActionIntroActivity.ACTION_TYPE_CHANGE_PHONE_NUMBER));
                },
                replaceUnderstood(getString(R.string.CheckPhoneNumberYes2)), v -> {
                    getMessagesController().removeSuggestion(0, "VALIDATE_PHONE_NUMBER");
                }
            ));
            items.add(UItem.asShadow(null));
        } else if (suggestions.contains("VALIDATE_PASSWORD")) {
            items.add(SuggestionCell.Factory.of(
                getString(R.string.YourPasswordHeader),
                getString(R.string.YourPasswordRemember),
                getString(R.string.YourPasswordRememberNo), v -> {
                    presentFragment(new TwoStepVerificationSetupActivity(TwoStepVerificationSetupActivity.TYPE_VERIFY, null));
                },
                getString(R.string.YourPasswordRememberYes), v -> {
                    getMessagesController().removeSuggestion(0, "VALIDATE_PASSWORD");
                }
            ));
            items.add(UItem.asShadow(null));
        }

        if (ios) {
            alkuFillIosItems(items);
            return;
        }

        if (accountNumbers.size() > 0) {
            items.add(UItem.asHeader(getString(R.string.SettingsAccounts)));
            for (int i = 0; i < accountNumbers.size(); ++i) {
                items.add(AccountCell.Factory.of(i, accountNumbers.get(i)));
            }
            items.add(UItem.asShadow(null));
        }

        items.add(SettingCell.Factory.of(100, 0xFF58BEFF, 0xFF185CD6, R.drawable.alkugram_header_eye, "AlkuGram", org.telegram.messenger.AlkuGramLang.alkuL("Невидимость, сохранение сообщений и другие функции", "Ghost mode, saving messages and other features", "隐身、保存消息和其他功能", "الإخفاء وحفظ الرسائل وميزات أخرى")));
        items.add(UItem.asShadow(null));

        if (addGramWalletItem(items)) {
            items.add(UItem.asShadow(null));
        }

        items.add(SettingCell.Factory.of(1, IconBackgroundColors.BLUE.top, IconBackgroundColors.BLUE.bottom, R.drawable.settings_account, getString(R.string.SettingsAccount), getString(R.string.SettingsAccountInfo)));
        items.add(SettingCell.Factory.of(2, IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom, R.drawable.settings_chat, getString(R.string.SettingsChat), getString(R.string.SettingsChatInfo)));
        items.add(SettingCell.Factory.of(3, IconBackgroundColors.GREEN.top, IconBackgroundColors.GREEN.bottom, R.drawable.settings_privacy, getString(R.string.SettingsPrivacySecurity), getString(R.string.SettingsPrivacySecurityInfo)));
        items.add(SettingCell.Factory.of(5, IconBackgroundColors.RED.top, IconBackgroundColors.RED.bottom, R.drawable.settings_sounds, getString(R.string.SettingsNotifications), getString(R.string.SettingsNotificationsInfo)));
        items.add(SettingCell.Factory.of(6, IconBackgroundColors.BLUE_DEEP.top, IconBackgroundColors.BLUE_DEEP.bottom, R.drawable.settings_data, getString(R.string.SettingsData), getString(R.string.SettingsDataInfo)));
        items.add(SettingCell.Factory.of(7, IconBackgroundColors.BLUE_ALT.top, IconBackgroundColors.BLUE_ALT.bottom, R.drawable.settings_folders, getString(R.string.SettingsFolders), getString(R.string.SettingsFoldersInfo)));
        items.add(SettingCell.Factory.of(8, IconBackgroundColors.CYAN.top, IconBackgroundColors.CYAN.bottom, R.drawable.settings_devices, getString(R.string.SettingsDevices), getString(R.string.SettingsDevicesInfo)));
        items.add(SettingCell.Factory.of(9, IconBackgroundColors.ORANGE_DEEP.top, IconBackgroundColors.ORANGE_DEEP.bottom, R.drawable.settings_power, getString(R.string.SettingsPowerSaving), getString(R.string.SettingsPowerSavingInfo)));
        items.add(SettingCell.Factory.of(10, IconBackgroundColors.PURPLE.top, IconBackgroundColors.PURPLE.bottom, R.drawable.settings_language, getString(R.string.SettingsLanguage), org.telegram.messenger.AlkuGramConfig.iosDesign ? null : LocaleController.getCurrentLanguageName(), org.telegram.messenger.AlkuGramConfig.iosDesign ? LocaleController.getCurrentLanguageName() : null));

        items.add(UItem.asShadow(null));

        if (!getMessagesController().premiumFeaturesBlocked()) {
            items.add(SettingCell.Factory.of(11, 0xFFB659FF, 0xFF617CFF, R.drawable.settings_premium, getString(R.string.TelegramPremium)));
        }
        if (getMessagesController().starsPurchaseAvailable()) {
            StarsController c = StarsController.getInstance(currentAccount);
            long balance = c.getBalance().amount;
            items.add(SettingCell.Factory.of(12, 0xFFEFA612, 0xFFE77512, R.drawable.settings_stars, getString(R.string.TelegramStars), null, c.balanceAvailable() && balance > 0 ? StarsIntroActivity.formatStarsAmount(c.getBalance(), 0.85f, ' ') : ""));
        }
        final StarsController tonEarnings = StarsController.getTonInstance(currentAccount);
        final TL_stars.StarsAmount tonBalance = tonEarnings.getBalance();
        if (tonEarnings.balanceAvailable() && tonBalance.positive()) {
            items.add(SettingCell.Factory.of(13, 0xFF1BA4ED, 0xFF1488E1, R.drawable.filled_gram_earnings, getString(R.string.GramEarnings), null, StarsIntroActivity.formatStarsAmount(tonBalance, 0.85f, ' ')));
        }

        TLGen_AttachMenuBots_attachMenuBots menuBots = MediaDataController.getInstance(UserConfig.selectedAccount).getAttachMenuBots();
        if (menuBots != null && menuBots.bots != null && !menuBots.bots.isEmpty()) {
            for (TLGen_AttachMenuBot attachMenuBot : menuBots.bots) {
                final long WALLET_BOT_ID = 1985737506L;
                // AlkuGram: "Скрыть Wallet" removes the @wallet mini app from the Settings list.
                if (attachMenuBot.show_in_side_menu && attachMenuBot.bot_id == WALLET_BOT_ID && !org.telegram.messenger.AlkuGramConfig.hideWallet) {
                    UItem item = SettingCell.Factory.ofBot(attachMenuBot, 0xFF1BA4ED, 0xFF1488E1, R.drawable.settings_wallet);
                    item.object = attachMenuBot;
                    items.add(item);
                }
            }
        }

        if (!getMessagesController().premiumFeaturesBlocked()) {
            items.add(SettingCell.Factory.of(15, 0xFFF45255, 0xFFDF3955, R.drawable.settings_dollar_circle, getString(R.string.TelegramBusiness)));
        }
        if (!getMessagesController().premiumPurchaseBlocked()) {
            if (getMessagesController().config.stargiftsMergedResaleEnabled.get()) {
                items.add(SettingCell.Factory.of(29, IconBackgroundColors.BLUE.top, IconBackgroundColors.BLUE.bottom, R.drawable.settings_business, TextCell.applyNewSpan(getString(R.string.WalletOnchainGiftTitle))));
            }
            items.add(SettingCell.Factory.of(16, 0xFFF38B31, 0xFFE26314, R.drawable.settings_gift, getString(R.string.SendAGift)));
        }
        if (items.get(items.size() - 1).viewType != UniversalAdapter.VIEW_TYPE_SHADOW)
            items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.SettingsHelp)));
        items.add(SettingCell.Factory.of(17, IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom, R.drawable.settings_ask, getString(R.string.AskAQuestion)));
        items.add(SettingCell.Factory.of(18, IconBackgroundColors.BLUE_LIGHT.top, IconBackgroundColors.BLUE_LIGHT.bottom, R.drawable.settings_faq, getString(R.string.TelegramFAQ)));
        items.add(SettingCell.Factory.of(23, IconBackgroundColors.PURPLE.top, IconBackgroundColors.PURPLE.bottom, R.drawable.settings_features, getString(R.string.TelegramFeatures)));
        items.add(SettingCell.Factory.of(19, IconBackgroundColors.GREEN.top, IconBackgroundColors.GREEN.bottom, R.drawable.settings_policy, getString(R.string.PrivacyPolicy)));

        if (BuildVars.LOGS_ENABLED || BuildVars.DEBUG_PRIVATE_VERSION) {
            items.add(UItem.asShadow(null));
            items.add(UItem.asHeader(getString(R.string.SettingsDebug)));
            items.add(SettingCell.Factory.of(20, 0xFF55CA47, 0xFF27B434, 0, getString(R.string.DebugSendLogs)));
            items.add(SettingCell.Factory.of(21, 0xFF55CA47, 0xFF27B434, 0, getString(R.string.DebugSendLastLogs)));
            items.add(SettingCell.Factory.of(22, 0xFFF45255, 0xFFDF3955, 0, getString(R.string.DebugClearLogs)));
        }

        items.add(UItem.asCustomShadow(versionView));
    }

    // region AlkuGram "Дизайн iOS"

    private static String alkuL(String ru, String en) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en);
    }

    private static String alkuL(String ru, String en, String zh, String ar) {
        return org.telegram.messenger.AlkuGramLang.alkuL(ru, en, zh, ar);
    }

    /** The height of the name's second line, when a skin shows one. */
    private int alkuNameExtra;
    private View alkuSubtitleRow;

    /** iPhone: a long name takes two lines instead of being cut. */
    private void alkuUpdateNameLines() {
        final android.text.TextPaint paint = alkuNameView.getTextPaint();
        final int icons = (alkuNameView.getRightDrawable() != null ? dp(28) : 0) + dp(8);
        final boolean two = paint.measureText(alkuNameView.getText().toString()) > AndroidUtilities.displaySize.x - dp(32) - icons;
        final int extra = two ? 33 : 0;
        if (alkuBarNameView != null) {
            alkuBarNameView.setMaxLines(two ? 2 : 1);
            alkuBarNameView.setAlignment(two ? android.text.Layout.Alignment.ALIGN_CENTER : android.text.Layout.Alignment.ALIGN_NORMAL);
            alkuBarNameView.requestLayout();
        }
        if (extra == alkuNameExtra) {
            return;
        }
        alkuNameExtra = extra;
        alkuNameView.setMaxLines(two ? 2 : 1);
        alkuNameView.setAlignment(two ? android.text.Layout.Alignment.ALIGN_CENTER : android.text.Layout.Alignment.ALIGN_NORMAL);
        alkuNameView.getLayoutParams().height = dp(36 + extra);
        final float s = AndroidUtilities.statusBarHeight / AndroidUtilities.density;
        ((android.view.ViewGroup.MarginLayoutParams) alkuSubtitleRow.getLayoutParams()).topMargin = dp(s + 163 + extra);
        alkuNameView.requestLayout();
        alkuSubtitleRow.requestLayout();
        if (listView != null && listView.adapter != null) {
            listView.adapter.update(false);
        }
        refreshSkin();
    }

    private int alkuHeaderHeightDp() {
        return (int) Math.ceil(AndroidUtilities.statusBarHeight / AndroidUtilities.density) + (skinned ? 209 : 222) + alkuNameExtra;
    }

    /** The pinned gifts orbiting the avatar, exactly like the profile header; in every skin. */
    private void alkuSetupGifts(Context context) {
        final long selfId = getUserConfig().getClientUserId();
        StarsController.getInstance(currentAccount).getProfileGiftsList(selfId);
        alkuGiftsView = new org.telegram.ui.Stars.ProfileGiftsView(context, currentAccount, selfId, avatarContainer, null, resourceProvider);
        alkuGiftsView.setCollapseProgress(1f, false);
        // before the first gifts: they get their pattern symbols only with the orbit
        alkuGiftsView.createOrbitFront();
        alkuGiftsFront = alkuGiftsView.orbitFront;
        alkuGiftsView.setOrbitPaused(isPaused());
        contentView.addView(alkuGiftsFront, contentView.indexOfChild(avatarGooey) + 1, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        topView.addView(alkuGiftsView, 0, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
    }

    private void alkuSetupIosHeader(Context context) {
        final float s = AndroidUtilities.statusBarHeight / AndroidUtilities.density;
        // 13.2: the avatar floats above the list (updateAvatarHide follows avatarTouchView and hides it into
        // the camera cutout), so only its place in the list moves: centered 74dp below the status bar.
        avatarTouchView.setLayoutParams(LayoutHelper.createFrame(120, 120, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 0, s + (skinned ? 12 : 14), 0, 0));
        cameraButton.setVisibility(View.GONE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 26);
        titleView.setLayoutParams(LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 16, s + 138, 16, 0));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, skinned ? 17 : 16);

        alkuSetupGifts(context);

        // Name with the emoji status, verification badges, like the profile.
        titleView.setVisibility(View.GONE);
        alkuNameView = new org.telegram.ui.ActionBar.SimpleTextView(context);
        alkuNameView.setTextSize(skinned ? 28 : 26);
        final android.graphics.Typeface nameFace = skinned ? org.telegram.ui.AlkuGram.AlkuGramSkinPage.typeface(500) : null;
        alkuNameView.setTypeface(nameFace != null ? nameFace : AndroidUtilities.bold());
        alkuNameView.setGravity(Gravity.CENTER);
        alkuNameView.setDrawablePadding(dp(4));
        alkuNameView.setRightDrawableOnClick(v -> alkuShowEmojiStatus(alkuNameView));
        topView.addView(alkuNameView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 36, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 16, s + (skinned ? 130 : 134), 16, 0));
        alkuStatusDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(alkuNameView, dp(24), AnimatedEmojiDrawable.CACHE_TYPE_KEYBOARD);
        alkuBotVerificationDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(alkuNameView, dp(17), AnimatedEmojiDrawable.CACHE_TYPE_KEYBOARD);
        alkuBotVerificationDrawable.offset(0, dp(1));
        final Drawable verifiedArea = context.getResources().getDrawable(R.drawable.verified_area).mutate();
        final Drawable verifiedCheck = context.getResources().getDrawable(R.drawable.verified_check).mutate();
        verifiedArea.setColorFilter(new PorterDuffColorFilter(0x66FFFFFF, PorterDuff.Mode.SRC_IN));
        verifiedCheck.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
        alkuVerifiedDrawable = new org.telegram.ui.Components.CombinedDrawable(verifiedArea, verifiedCheck);

        if (skinned) {
            // iPhone: the header's name at 0.6 (titleMinScale), so it breaks at the same place, level with the buttons
            alkuBarNameView = new org.telegram.ui.ActionBar.SimpleTextView(context) {
                @Override
                protected void onAttachedToWindow() {
                    super.onAttachedToWindow();
                    if (alkuBarStatusDrawable != null) alkuBarStatusDrawable.attach();
                }

                @Override
                protected void onDetachedFromWindow() {
                    super.onDetachedFromWindow();
                    if (alkuBarStatusDrawable != null) alkuBarStatusDrawable.detach();
                }
            };
            alkuBarNameView.setTextSize(17);
            alkuBarNameView.setTypeface(nameFace != null ? nameFace : AndroidUtilities.bold());
            alkuBarNameView.setGravity(Gravity.CENTER);
            alkuBarNameView.setDrawablePadding(dp(3));
            alkuBarStatusDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(alkuBarNameView, dp(18), AnimatedEmojiDrawable.CACHE_TYPE_KEYBOARD);
            contentView.addView(alkuBarNameView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 44, Gravity.TOP, 88, s + (hasMainTabs ? 10 : 5.5f), 88, 0));
        }

        // Rating badge + phone and username in one centered row.
        ((android.view.ViewGroup) subtitleView.getParent()).removeView(subtitleView);
        final LinearLayout subtitleRow = new LinearLayout(context);
        alkuSubtitleRow = subtitleRow;
        alkuNameExtra = 0;
        subtitleRow.setOrientation(LinearLayout.HORIZONTAL);
        subtitleRow.setGravity(Gravity.CENTER);
        alkuRatingView = new org.telegram.ui.Components.StarRatingView(context);
        alkuRatingView.setResourcesProvider(resourceProvider);
        alkuRatingView.setVisibility(true);
        alkuRatingView.setOnClickListener(v -> alkuOnClick(SettingCell.Factory.of(34, 0, 0, 0, null), v));
        subtitleRow.addView(alkuRatingView, LayoutHelper.createLinear(28, 28, Gravity.CENTER_VERTICAL, 0, 0, 2, 0));
        subtitleView.setSingleLine();
        subtitleRow.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        topView.addView(subtitleRow, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 28, Gravity.CENTER_HORIZONTAL | Gravity.TOP, 16, s + (skinned ? 163 : 172), 16, 0));
        getNotificationCenter().addObserver(this, NotificationCenter.userInfoDidLoad);

        // iOS: the QR code is a glass circle level with "Edit" (the action bar's own left button sat lower, in another
        // glass, and the header above it took its taps). The action bar keeps its left button only as "back" in search.
        alkuQrButton = new FrameLayout(context);
        alkuQrIcon = new ImageView(context);
        alkuQrIcon.setScaleType(ImageView.ScaleType.CENTER);
        alkuQrIcon.setImageResource(R.drawable.outline_header_qr_24);
        alkuQrButton.addView(alkuQrIcon, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        alkuQrButton.setContentDescription(getString(R.string.QrCode));
        alkuQrButton.setOnClickListener(v -> {
            final Bundle args = new Bundle();
            args.putLong("user_id", getUserConfig().getClientUserId());
            args.putBoolean(QrShareActivity.ARG_IMMEDIATE, true);
            presentFragment(new QrShareActivity(args));
        });
        ScaleStateListAnimator.apply(alkuQrButton);
        // iPhone: with a skin the buttons stay above the list while it scrolls
        (skinned ? contentView : topView).addView(alkuQrButton, LayoutHelper.createFrame(44, 44, Gravity.LEFT | Gravity.TOP, 16, s + (skinned ? 10 : 8), 0, 0));

        alkuEditButton = new TextView(context);
        alkuEditButton.setText(alkuL("Изм.", getString(R.string.Edit)));
        alkuEditButton.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        alkuEditButton.setTypeface(AndroidUtilities.bold());
        alkuEditButton.setGravity(Gravity.CENTER);
        alkuEditButton.setPadding(dp(16), 0, dp(16), 0);
        alkuEditButton.setOnClickListener(v -> presentSettingFragment(new UserInfoActivity()));
        ScaleStateListAnimator.apply(alkuEditButton);
        (skinned ? contentView : topView).addView(alkuEditButton, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 44, Gravity.RIGHT | Gravity.TOP, 0, s + (skinned ? hasMainTabs ? 10 : 5.5f : 8), 16, 0));

        if (alkuGiftsFront != null) {
            alkuGiftsFront.setGiftsOnly(alkuQrButton, alkuEditButton);
        }

        // iOS has no search / overflow here: search lives in the tab bar bubble, "Log Out" in Edit.
        searchItem.setVisibility(View.GONE);
        otherItem.setVisibility(View.GONE);
        alkuHeader.updateTextColors();
    }

    /** Opens the settings search (the tab bar search bubble while Settings is open). */
    public void alkuOpenSearch() {
        if (searchItem != null) {
            searchItem.setVisibility(View.VISIBLE);
            // Telegram 13.4: Settings has the simple action bar, not the old ActionBar (null here: the bubble crashed)
            if (simpleActionBar != null) {
                simpleActionBar.openSearchField(true);
            } else if (actionBar != null) {
                actionBar.onSearchFieldVisibilityChanged(searchItem.toggleSearch(true));
            }
        }
    }

    // region AlkuGram: the profile's backdrop over the whole page (iOS PeerInfoBackdropTheme)

    /** Null outside the iOS design. */
    private org.telegram.ui.AlkuGram.AlkuGramProfileBackdrop alkuCreateBackdrop() {
        if (alkuBackdrop == null && org.telegram.messenger.AlkuGramConfig.iosDesign) {
            alkuBackdrop = new org.telegram.ui.AlkuGram.AlkuGramProfileBackdrop(getResourceProvider());
        }
        return alkuBackdrop;
    }

    private MessagesController.PeerColor alkuPeerColor(TLGen_User user) {
        final MessagesController.PeerColor color = user == null ? null : MessagesController.PeerColor.fromCollectible(user.emoji_status);
        if (color != null || user == null) {
            return color;
        }
        final MessagesController.PeerColors colors = getMessagesController().profilePeerColors;
        final int colorId = UserObject.getProfileColorId(user);
        return colors == null || colorId < 0 ? null : colors.getColor(colorId);
    }

    /** 0: the plain theme. The search is a list of its own over the plain theme, as on iPhone. */
    private int alkuBackdropEdge(MessagesController.PeerColor color) {
        return color == null || !skinned || skinFailedId != null || animatorSearchPageVisible.getValue() ? 0 : color.getBgColor1(Theme.isCurrentThemeDark());
    }

    /** The colour the page is tinted with, 0 for none: the bottom bar's glass takes it. */
    int alkuPageTint() {
        return alkuTinted() ? alkuBackdrop.getEdge() : 0;
    }

    private boolean alkuTinted() {
        return alkuBackdrop != null && alkuBackdrop.isActive();
    }

    private void alkuUpdateBackdrop() {
        if (alkuBackdrop == null || alkuHeader == null || !alkuBackdrop.setEdge(alkuBackdropEdge(alkuHeader.peerColor))) {
            return;
        }
        if (alkuFadeColor != null) {
            alkuFadeColor.setColor(getThemedColor(Theme.key_windowBackgroundGray));
        }
        if (skinPage != null) {
            skinPage.updateTheme();
        }
        if (skinNoticeCell != null) {
            skinNoticeCell.updateColors();
        }
        if (navigationBar != null) {
            updateColors();
        }
        alkuHeader.invalidate();
        actionBarFadeView.invalidate();
        contentView.invalidate();
        if (fragmentView != null && !isPaused()) {
            checkSystemBarColors();
        }
    }

    /** This screen's own colours; getResourceProvider() stays plain, windows opened from here take it. */
    @Override
    public int getThemedColor(int key) {
        return alkuTinted() ? alkuBackdrop.getColor(key) : super.getThemedColor(key);
    }

    @Override
    public boolean isLightStatusBar() {
        return !alkuTinted() && super.isLightStatusBar();
    }

    @Override
    public org.telegram.ui.ActionBar.SimpleActionBar createSimpleActionBar(Context context) {
        if (alkuCreateBackdrop() == null) {
            return super.createSimpleActionBar(context);
        }
        final Theme.ResourcesProvider plain = resourceProvider;
        resourceProvider = alkuBackdrop;
        try {
            return super.createSimpleActionBar(context);
        } finally {
            resourceProvider = plain;
        }
    }

    // endregion

    /** iPhone (PeerInfoHeaderNode alkuGramPresenceBadge): "Alk" after the phone and username of an AlkuGram user. */
    private void alkuUpdateBadge(TLGen_User user) {
        if (!alkuIos || !org.telegram.messenger.AlkuGramConfig.iosDesign) {
            return;
        }
        final TextView view = subtitleView;
        final boolean show = user != null && !user.bot && view.length() > 0
            && org.telegram.messenger.AlkuGramPresence.isAlkuGramUserAsync(user.id, () -> {
                if (view == subtitleView) {
                    alkuUpdateBadge(user);
                }
            });
        if (show == (view.getCompoundDrawables()[2] != null)) {
            return;
        }
        view.setCompoundDrawablePadding(show ? dp(4) : 0);
        view.setCompoundDrawablesWithIntrinsicBounds(null, null, show ? new org.telegram.ui.AlkuGram.AlkuGramPresenceBadgeDrawable(view) : null, null);
    }

    private class AlkuIosHeaderView extends FrameLayout {

        private MessagesController.PeerColor peerColor;
        private final Paint coverPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF avatarRect = new RectF();
        private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable emoji = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(this, false, dp(20), AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC);
        private long emojiId;
        private int lastColor1, lastColor2, lastHeight;
        private final Paint backdropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private MessagesController.PeerColor backdropColor;
        private boolean backdropDark;
        private int backdropWidth, backdropHeight;

        AlkuIosHeaderView(Context context) {
            super(context);
            setWillNotDraw(false);
        }

        boolean hasCover() {
            return peerColor != null;
        }

        void setUser(TLGen_User user) {
            peerColor = alkuPeerColor(user);
            alkuUpdateBackdrop();
            alkuUpdateName(user);
            final long newEmojiId = user == null ? 0 : UserObject.getProfileEmojiId(user);
            if (newEmojiId != emojiId) {
                emojiId = newEmojiId;
                emoji.set(emojiId, false);
            }
            if (peerColor != null) {
                emoji.setColor(peerColor.patternColor != 0 ? peerColor.patternColor : PeerColorActivity.adaptProfileEmojiColor(peerColor.getBgColor1(Theme.isCurrentThemeDark())));
            }
            updateTextColors();
            invalidate();
        }

        void updateTextColors() {
            final boolean cover = hasCover();
            if (alkuNameView != null) {
                alkuNameView.setTextColor(cover ? Color.WHITE : getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            }
            if (alkuBarNameView != null) {
                // over the page, whose tint goes with the search and a failed skin
                alkuBarNameView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            }
            if (alkuRatingView != null) {
                alkuRatingView.updateColors(peerColor);
            }
            titleView.setTextColor(cover ? Color.WHITE : getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            subtitleView.setTextColor(cover ? 0xB3FFFFFF : getThemedColor(Theme.key_windowBackgroundWhiteGrayText));
            final int glyph = cover ? Color.WHITE : getThemedColor(Theme.key_windowBackgroundWhiteBlackText);
            if (alkuQrIcon != null) {
                alkuQrIcon.setColorFilter(new PorterDuffColorFilter(glyph, PorterDuff.Mode.SRC_IN));
                alkuQrButton.setBackground(glassBackground(true));
            }
            if (alkuEditButton != null) {
                alkuEditButton.setTextColor(glyph);
                alkuEditButton.setBackground(glassBackground(false));
            }
        }

        private Drawable glassBackground(boolean circle) {
            // Liquid glass on a cover too: dark glass, so the white glyphs stay readable on any photo or color.
            final org.telegram.ui.AlkuGram.AlkuGramGlassDrawable glass = new org.telegram.ui.AlkuGram.AlkuGramGlassDrawable();
            if (hasCover()) {
                glass.setDarkOverride(true);
                if (skinned) {
                    glass.setTint(org.telegram.ui.AlkuGram.AlkuGramProfileBackdrop.glassButton(peerColor.getBgColor1(Theme.isCurrentThemeDark())));
                }
            }
            return glass;
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            emoji.attach();
            if (alkuStatusDrawable != null) {
                alkuStatusDrawable.attach();
                alkuBotVerificationDrawable.attach();
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            emoji.detach();
            if (alkuStatusDrawable != null) {
                alkuStatusDrawable.detach();
                alkuBotVerificationDrawable.detach();
            }
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            if (alkuGiftsView != null) {
                final int coverBottom = getHeight() - dp(18);
                alkuGiftsView.setBounds(0, getWidth(), 0, false, coverBottom);
                if (alkuGiftsFront == null) {
                    alkuGiftsView.setExpandCoords(coverBottom);
                }
            }
        }

        /**
         * iOS PeerInfoCoverComponent: the cover ends in the page's colour, so there is no edge above the cards. It goes
         * on above the header for the overscroll (the page does not clip it).
         */
        private void drawBackdrop(Canvas canvas) {
            final boolean dark = Theme.isCurrentThemeDark();
            final int width = getWidth(), height = getHeight();
            final float cx = width / 2f, cy = avatarTouchView.getTop() + avatarTouchView.getHeight() / 2f;
            final float glow = dp(150);
            final boolean collectible = peerColor.id == -1;
            if (backdropColor != peerColor || backdropDark != dark || backdropWidth != width || backdropHeight != height) {
                backdropColor = peerColor;
                backdropDark = dark;
                backdropWidth = width;
                backdropHeight = height;
                final int edge = peerColor.getBgColor1(dark), center = peerColor.getBgColor2(dark);
                if (collectible) {
                    final Matrix matrix = new Matrix();
                    matrix.setScale(Math.max(1f, width / 2f), dp(127));
                    matrix.postTranslate(cx, cy);
                    final RadialGradient gradient = new RadialGradient(0, 0, 1f, center, edge, Shader.TileMode.CLAMP);
                    gradient.setLocalMatrix(matrix);
                    backdropPaint.setShader(gradient);
                } else {
                    backdropPaint.setShader(new LinearGradient(0, height, 0, height - dp(254), edge, center, Shader.TileMode.CLAMP));
                    final int[] colors = new int[6];
                    for (int i = 0; i < colors.length; ++i) {
                        final float step = 1f - i / 5f;
                        colors[i] = Theme.multAlpha(Color.WHITE, 0.4f * step * step);
                    }
                    glowPaint.setShader(new RadialGradient(cx, cy, glow, colors, null, Shader.TileMode.CLAMP));
                }
            }
            final int above = -dp(200);
            canvas.drawRect(0, above, width, height, backdropPaint);
            if (!collectible) {
                canvas.drawRect(cx - glow, cy - glow, cx + glow, Math.min(height, cy + glow), glowPaint);
            }
            if (emojiId != 0) {
                // the place of the avatar in the header: the avatar itself floats away with the scroll
                final float half = dp(avatarSizeDp()) / 2f;
                avatarRect.set(cx - half, cy - half, cx + half, cy + half);
                canvas.save();
                canvas.clipRect(0, above, width, height);
                StarGiftPatterns.drawProfileAnimatedPattern(canvas, emoji, width, cy * 2, 1f, avatarRect, 1f);
                canvas.restore();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (peerColor == null) {
                return;
            }
            if (alkuTinted()) {
                drawBackdrop(canvas);
                return;
            }
            final boolean dark = Theme.isCurrentThemeDark();
            final int color1 = peerColor.getBgColor1(dark), color2 = peerColor.getBgColor2(dark);
            final int bottom = getHeight() - dp(18);
            avatarRect.set(
                avatarContainer.getX() + avatarView.getX(), avatarContainer.getY() + avatarView.getY(),
                avatarContainer.getX() + avatarView.getX() + avatarView.getWidth(), avatarContainer.getY() + avatarView.getY() + avatarView.getHeight()
            );
            if (coverPaint.getShader() == null || lastColor1 != color1 || lastColor2 != color2 || lastHeight != getHeight()) {
                lastColor1 = color1;
                lastColor2 = color2;
                lastHeight = getHeight();
                coverPaint.setShader(new RadialGradient(getWidth() / 2f, avatarRect.centerY(), Math.max(dp(96) * 2, getWidth() * 0.7f), new int[] { color2, color1 }, new float[] { 0, 1 }, Shader.TileMode.CLAMP));
            }
            canvas.drawRect(0, 0, getWidth(), bottom, coverPaint);
            if (emojiId != 0) {
                canvas.save();
                canvas.clipRect(0, 0, getWidth(), bottom);
                StarGiftPatterns.drawProfileAnimatedPattern(canvas, emoji, getWidth(), avatarRect.centerY() * 2, 1f, avatarRect, 1f);
                canvas.restore();
            }
        }
    }

    private void alkuUpdateName(TLGen_User user) {
        if (alkuNameView == null || user == null) {
            return;
        }
        alkuNameView.setText(UserObject.getUserName(user));
        alkuNameView.setRightDrawable2(user.verified ? alkuVerifiedDrawable : null);
        final int now = getConnectionsManager().getCurrentTime();
        final int statusUntil = DialogObject.getEmojiStatusUntil(user.emoji_status);
        if (DialogObject.getEmojiStatusDocumentId(user.emoji_status) != 0 && (statusUntil <= 0 || statusUntil > now)) {
            alkuStatusDrawable.set(DialogObject.getEmojiStatusDocumentId(user.emoji_status), false);
            alkuStatusDrawable.setParticles(user.emoji_status instanceof TLRPC.TL_emojiStatusCollectible, false);
            alkuNameView.setRightDrawable(alkuStatusDrawable);
        } else if (getMessagesController().isPremiumUser(user)) {
            final Drawable star = getContext().getResources().getDrawable(R.drawable.msg_premium_liststar).mutate();
            star.setColorFilter(new PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN));
            alkuStatusDrawable.set(star, false);
            alkuStatusDrawable.setParticles(false, false);
            alkuNameView.setRightDrawable(alkuStatusDrawable);
        } else {
            alkuNameView.setRightDrawable(null);
        }
        alkuStatusDrawable.setColor(alkuHeader != null && alkuHeader.hasCover() ? Color.WHITE : getThemedColor(Theme.key_windowBackgroundWhiteBlueText));
        if (alkuBarNameView != null) {
            final long barStatus = DialogObject.getEmojiStatusDocumentId(user.emoji_status);
            final boolean hasStatus = barStatus != 0 && (statusUntil <= 0 || statusUntil > now);
            alkuBarNameView.setText(UserObject.getUserName(user));
            if (hasStatus) {
                alkuBarStatusDrawable.set(barStatus, false);
                alkuBarStatusDrawable.setColor(alkuTinted() ? Color.WHITE : getThemedColor(Theme.key_windowBackgroundWhiteBlueText));
            }
            alkuBarNameView.setRightDrawable(hasStatus ? alkuBarStatusDrawable : null);
        }
        if (user.bot_verification_icon != 0) {
            alkuBotVerificationDrawable.set(user.bot_verification_icon, false);
            alkuBotVerificationDrawable.setColor(0xB3FFFFFF);
            alkuNameView.setLeftDrawable(alkuBotVerificationDrawable);
        } else {
            alkuNameView.setLeftDrawable(null);
        }
        if (skinned) {
            alkuUpdateNameLines();
        }

        final TLGen_UserFull full = getMessagesController().getUserFull(getUserConfig().getClientUserId());
        if (full == null) {
            final TLGen_User self = getUserConfig().getCurrentUser();
            if (self != null) {
                getMessagesController().loadFullUser(self, classGuid, false);
            }
        }
        if (alkuRatingView != null) {
            alkuRatingView.set(full != null ? full.stars_rating : null);
        }
        if (alkuGiftsView != null) {
            alkuGiftsView.update();
        }
    }

    private void alkuFillIosItems(ArrayList<UItem> items) {
        final TLGen_User self = getUserConfig().getCurrentUser();
        final int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueText);
        final boolean hasPhoto = self != null && self.photo != null && !(self.photo instanceof TLRPC.TL_userProfilePhotoEmpty);

        // Edit: status, color, photo (accent rows like iOS).
        if (self != null && self.premium) {
            items.add(SettingCell.Factory.ofAction(30, R.drawable.msg_emoji_smiles, self.emoji_status instanceof TLRPC.TL_emojiStatusEmpty || self.emoji_status == null ? alkuL("Установить эмодзи-статус", "Set Emoji Status", "设置表情状态", "تعيين حالة الإيموجي") : alkuL("Сменить эмодзи-статус", "Change Emoji Status", "更换表情状态", "تغيير حالة الإيموجي")));
        }
        items.add(SettingCell.Factory.ofAction(31, R.drawable.menu_profile_colors, alkuL("Изменить цвет профиля", "Change Profile Color", "更改个人资料颜色", "تغيير لون الملف الشخصي")));
        items.add(SettingCell.Factory.ofAction(32, R.drawable.msg_addphoto, hasPhoto ? alkuL("Изменить фотографию", "Change Profile Photo", "更换头像", "تغيير صورة الملف الشخصي") : alkuL("Установить фотографию", "Set Profile Photo", "设置头像", "تعيين صورة الملف الشخصي")));
        items.add(UItem.asShadow(null));

        // Accounts.
        for (int i = 0; i < accountNumbers.size(); ++i) {
            items.add(AccountCell.Factory.of(i, accountNumbers.get(i)));
        }
        items.add(SettingCell.Factory.ofAction(33, R.drawable.msg_add, alkuL("Добавить аккаунт", "Add Account", "添加账号", "إضافة حساب")));
        items.add(UItem.asShadow(null));

        // Wallet: its own section above My Profile.
        if (addGramWalletItem(items)) {
            items.add(UItem.asShadow(null));
        }

        items.add(SettingCell.Factory.of(34, 0xFFFF6B6B, 0xFFF0424C, R.drawable.settings_account, alkuL("Мой профиль", "My Profile", "我的个人资料", "ملفي الشخصي")));
        items.add(UItem.asShadow(null));

        // Shortcuts.
        items.add(SettingCell.Factory.of(35, 0xFF3AA2FF, 0xFF1B7CF2, R.drawable.msg_saved, alkuL("Избранное", "Saved Messages", "收藏夹", "الرسائل المحفوظة")));
        items.add(SettingCell.Factory.of(36, 0xFF5AD95F, 0xFF34C759, R.drawable.settings_calls, alkuL("Недавние звонки", "Recent Calls", "最近通话", "المكالمات الأخيرة")));
        items.add(SettingCell.Factory.of(8, 0xFFFFB443, 0xFFFF9500, R.drawable.settings_devices, alkuL("Устройства", "Devices", "设备", "الأجهزة")));
        items.add(SettingCell.Factory.of(7, 0xFF5AC8FA, 0xFF32ADE6, R.drawable.settings_folders, alkuL("Папки с чатами", "Chat Folders", "聊天文件夹", "مجلدات الدردشة")));
        items.add(UItem.asShadow(null));

        // Advanced.
        // AlkuGram (iOS 13.2): the same glyphs and rows as the iOS settings list
        items.add(SettingCell.Factory.of(5, 0xFFFF6B6B, 0xFFF0424C, R.drawable.alkugram_ios_settings_bell, alkuL("Уведомления и звуки", "Notifications and Sounds", "通知和声音", "الإشعارات والأصوات")));
        items.add(SettingCell.Factory.of(3, 0xFF9A9AA0, 0xFF7C7C82, R.drawable.alkugram_ios_settings_lock, alkuL("Конфиденциальность", "Privacy and Security", "隐私与安全", "الخصوصية والأمان")));
        items.add(SettingCell.Factory.of(6, 0xFF5AD95F, 0xFF34C759, R.drawable.alkugram_ios_settings_data, alkuL("Данные и память", "Data and Storage", "数据和存储", "البيانات والتخزين")));
        items.add(SettingCell.Factory.of(2, 0xFF5AC8FA, 0xFF3A9BF2, R.drawable.alkugram_ios_settings_appearance, alkuL("Оформление", "Appearance", "外观", "المظهر")));
        items.add(SettingCell.Factory.of(9, 0xFFFFB443, 0xFFFF9500, R.drawable.settings_power, alkuL("Энергосбережение", "Power Saving", "省电", "توفير الطاقة"), null, LiteMode.getPowerSaverLevel() > 0 ? alkuL("Вкл", "On", "开", "تشغيل") : alkuL("Выкл", "Off", "关", "إيقاف")));
        items.add(SettingCell.Factory.of(37, 0xFF5856D6, 0xFF3A7BFF, R.drawable.alkugram_header_activity, alkuL("Фоновая активность", "Background Activity", "后台活动", "النشاط في الخلفية"), null, org.telegram.messenger.AlkuGramConfig.backgroundActivityEnabled ? alkuL("Вкл", "On", "开", "تشغيل") : alkuL("Выкл", "Off", "关", "إيقاف")));
        items.add(SettingCell.Factory.of(38, 0xFF5AC8FA, 0xFF2A8BFF, R.drawable.alkugram_ios_settings_moon, "LARP"));
        items.add(SettingCell.Factory.of(40, 0xFF9C8CFF, 0xFF5E5CE6, R.drawable.alkugram_ios_settings_bubbles, alkuL("Нижняя панель", "Bottom Bar", "底部栏", "الشريط السفلي")));
        items.add(SettingCell.Factory.of(41, 0xFF5AD95F, 0xFF28A745, R.drawable.alkugram_ios_settings_bubbles, alkuL("Восстановить переписки", "Restore Conversations", "恢复聊天记录", "استعادة المحادثات")));
        items.add(SettingCell.Factory.of(10, IconBackgroundColors.PURPLE.top, IconBackgroundColors.PURPLE.bottom, R.drawable.settings_language, alkuL("Язык", "Language", "语言", "اللغة"), null, LocaleController.getCurrentLanguageName()));
        items.add(UItem.asShadow(null));

        // Camera (iOS: its own section).
        items.add(SettingCell.Factory.of(39, 0xFF8E8E93, 0xFF48484A, R.drawable.msg_camera, alkuL("Управление камерой", "Camera Control", "相机控制", "التحكم بالكاميرا")));
        items.add(UItem.asShadow(null));

        // Payments.
        if (!getMessagesController().premiumFeaturesBlocked()) {
            items.add(SettingCell.Factory.of(11, 0xFFB659FF, 0xFF617CFF, R.drawable.settings_premium, getString(R.string.TelegramPremium)));
        }
        if (getMessagesController().starsPurchaseAvailable()) {
            StarsController c = StarsController.getInstance(currentAccount);
            long balance = c.getBalance().amount;
            items.add(SettingCell.Factory.of(12, 0xFFEFA612, 0xFFE77512, R.drawable.settings_stars, alkuL("Мои звёзды", "My Stars", "我的星星", "نجومي"), null, c.balanceAvailable() && balance > 0 ? StarsIntroActivity.formatStarsAmount(c.getBalance(), 0.85f, ' ') : ""));
        }
        StarsController.getInstance(currentAccount, true).getBalance();
        if (ApplicationLoader.isBetaBuild() || ApplicationLoader.isStandaloneBuild() || ApplicationLoader.isHuaweiStoreBuild() || (StarsController.getInstance(currentAccount, true).balanceAvailable() && (StarsController.getInstance(currentAccount, true).hasTransactions() || StarsController.getInstance(currentAccount, true).getBalance().positive()))) {
            StarsController c = StarsController.getTonInstance(currentAccount);
            long balance = c.getBalance().amount;
            items.add(SettingCell.Factory.of(13, 0xFF1BA4ED, 0xFF1488E1, R.drawable.settings_gram_24, getString(R.string.MyTON), null, c.balanceAvailable() && balance > 0 ? StarsIntroActivity.formatStarsAmount(c.getBalance(), 0.85f, ' ') : ""));
        }
        TLGen_AttachMenuBots_attachMenuBots menuBots = MediaDataController.getInstance(UserConfig.selectedAccount).getAttachMenuBots();
        if (menuBots != null && menuBots.bots != null) {
            for (TLGen_AttachMenuBot attachMenuBot : menuBots.bots) {
                final long WALLET_BOT_ID = 1985737506L;
                if (attachMenuBot.show_in_side_menu && attachMenuBot.bot_id == WALLET_BOT_ID && !org.telegram.messenger.AlkuGramConfig.hideWallet) {
                    UItem item = SettingCell.Factory.ofBot(attachMenuBot, 0xFF1BA4ED, 0xFF1488E1, R.drawable.settings_wallet);
                    item.object = attachMenuBot;
                    items.add(item);
                }
            }
        }
        if (!getMessagesController().premiumFeaturesBlocked()) {
            items.add(SettingCell.Factory.of(15, 0xFFF45255, 0xFFDF3955, R.drawable.settings_business, getString(R.string.TelegramBusiness)));
        }
        if (!getMessagesController().premiumPurchaseBlocked()) {
            items.add(SettingCell.Factory.of(16, 0xFF2FD2C6, 0xFF1FB5B0, R.drawable.settings_gift, alkuL("Отправить подарок", "Send a Gift", "发送礼物", "إرسال هدية")));
        }
        if (items.get(items.size() - 1).viewType != UniversalAdapter.VIEW_TYPE_SHADOW) {
            items.add(UItem.asShadow(null));
        }

        // Support.
        items.add(SettingCell.Factory.of(17, IconBackgroundColors.ORANGE.top, IconBackgroundColors.ORANGE.bottom, R.drawable.settings_ask, alkuL("Задать вопрос", "Ask a Question", "提问", "طرح سؤال")));
        items.add(SettingCell.Factory.of(18, IconBackgroundColors.BLUE_LIGHT.top, IconBackgroundColors.BLUE_LIGHT.bottom, R.drawable.settings_faq, alkuL("Вопросы о Telegram", "Telegram FAQ", "Telegram 常见问题", "أسئلة Telegram الشائعة")));
        items.add(SettingCell.Factory.of(23, 0xFFFFCC00, 0xFFFFB300, R.drawable.settings_features, alkuL("Возможности Telegram", "Telegram Features", "Telegram 功能", "ميزات Telegram")));

        if (BuildVars.LOGS_ENABLED || BuildVars.DEBUG_PRIVATE_VERSION) {
            items.add(UItem.asShadow(null));
            items.add(UItem.asHeader(getString(R.string.SettingsDebug)));
            items.add(SettingCell.Factory.of(20, 0xFF55CA47, 0xFF27B434, 0, getString(R.string.DebugSendLogs)));
            items.add(SettingCell.Factory.of(21, 0xFF55CA47, 0xFF27B434, 0, getString(R.string.DebugSendLastLogs)));
            items.add(SettingCell.Factory.of(22, 0xFFF45255, 0xFFDF3955, 0, getString(R.string.DebugClearLogs)));
        }
        items.add(UItem.asCustomShadow(versionView));
    }

    private boolean alkuOnClick(UItem item, View view) {
        switch (item.id) {
            case 30:
                alkuShowEmojiStatus(view);
                return true;
            case 31:
                presentSettingFragment(new PeerColorActivity(0));
                return true;
            case 32:
                avatarTouchView.callOnClick();
                return true;
            case 33: {
                int freeAccounts = 0;
                Integer availableAccount = null;
                for (int a = UserConfig.MAX_ACCOUNT_COUNT - 1; a >= 0; a--) {
                    if (!UserConfig.getInstance(a).isClientActivated()) {
                        freeAccounts++;
                        if (availableAccount == null) {
                            availableAccount = a;
                        }
                    }
                }
                if (!UserConfig.hasPremiumOnAccounts()) {
                    freeAccounts -= (UserConfig.MAX_ACCOUNT_COUNT - UserConfig.MAX_ACCOUNT_DEFAULT_COUNT);
                }
                if (freeAccounts > 0 && availableAccount != null) {
                    presentFragment(new LoginActivity(availableAccount));
                } else if (!UserConfig.hasPremiumOnAccounts()) {
                    showDialog(new org.telegram.ui.Components.Premium.LimitReachedBottomSheet(this, getContext(), org.telegram.ui.Components.Premium.LimitReachedBottomSheet.TYPE_ACCOUNTS, currentAccount, null));
                }
                return true;
            }
            case 34: {
                Bundle args = new Bundle();
                args.putLong("user_id", getUserConfig().getClientUserId());
                args.putBoolean("my_profile", true);
                presentSettingFragment(new ProfileActivity(args));
                return true;
            }
            case 35: {
                Bundle args = new Bundle();
                args.putLong("user_id", getUserConfig().getClientUserId());
                presentFragment(new ChatActivity(args));
                return true;
            }
            case 36:
                presentSettingFragment(new CallLogActivity());
                return true;
            case 37:
                presentSettingFragment(new org.telegram.ui.AlkuGram.AlkuGramBackgroundActivity());
                return true;
            case 38:
                presentSettingFragment(new org.telegram.ui.AlkuGram.AlkuGramLarpActivity());
                return true;
            case 39:
                presentSettingFragment(new org.telegram.ui.AlkuGram.AlkuGramCameraActivity());
                return true;
            case 40:
                presentSettingFragment(new org.telegram.ui.AlkuGram.AlkuGramTabBarActivity());
                return true;
            case 41:
                org.telegram.ui.AlkuGram.AlkuGramSettingsActivity.showRestoreConversations(this);
                return true;
        }
        return false;
    }

    private SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow alkuStatusPopup;

    private void alkuShowEmojiStatus(View anchor) {
        if (alkuStatusPopup != null || getParentActivity() == null) {
            return;
        }
        final TLGen_User user = getUserConfig().getCurrentUser();
        final SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[] popup = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[1];
        SelectAnimatedEmojiDialog layout = new SelectAnimatedEmojiDialog(this, getContext(), true, 0, SelectAnimatedEmojiDialog.TYPE_EMOJI_STATUS, getResourceProvider()) {
            @Override
            protected void onEmojiSelected(View emojiView, Long documentId, TLRPC.Document document, TL_stars.TL_starGiftUnique gift, Integer until) {
                final TLRPC.EmojiStatus emojiStatus;
                if (documentId == null) {
                    emojiStatus = new TLRPC.TL_emojiStatusEmpty();
                } else if (gift != null) {
                    final TLRPC.TL_inputEmojiStatusCollectible status = new TLRPC.TL_inputEmojiStatusCollectible();
                    status.collectible_id = gift.id;
                    if (until != null) {
                        status.flags |= 1;
                        status.until = until;
                    }
                    emojiStatus = status;
                } else {
                    final TLRPC.TL_emojiStatus status = new TLRPC.TL_emojiStatus();
                    status.document_id = documentId;
                    if (until != null) {
                        status.flags |= 1;
                        status.until = until;
                    }
                    emojiStatus = status;
                }
                getMessagesController().updateEmojiStatus(emojiStatus, gift);
                if (popup[0] != null) {
                    popup[0].dismiss();
                }
            }
        };
        if (user != null && DialogObject.getEmojiStatusUntil(user.emoji_status) > 0) {
            layout.setExpireDateHint(DialogObject.getEmojiStatusUntil(user.emoji_status));
        }
        layout.setSaveState(1);
        popup[0] = alkuStatusPopup = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow(layout, LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT) {
            @Override
            public void dismiss() {
                super.dismiss();
                alkuStatusPopup = null;
            }
        };
        popup[0].showAsDropDown(anchor, dp(16), -dp(8), Gravity.TOP);
        popup[0].dimBehind();
    }

    // endregion

    private static final int GRAM_WALLET_ITEM_ID = 25;
    /** The balance the Gram wallet row was built with (refreshed on {@link NotificationCenter#walletUpdate}). */
    private long shownGramWalletBalance = -1;
    /** Whether the list was built with the Gram wallet row (it appears once a wallet is found). */
    private boolean shownGramWallet;

    /** The Gram wallet row (app config {@code wallet_available}) with the balance; returns whether it was added. */
    private boolean addGramWalletItem(ArrayList<UItem> items) {
        shownGramWallet = getMessagesController().config.walletAvailable.get();
        if (!shownGramWallet) {
            return false;
        }
        // Telegram 13.5: the balance with the staked GRAM
        final long balance = GramWalletStaking.getInstance(currentAccount).getTotalBalance();
        shownGramWalletBalance = balance;
        items.add(SettingCell.Factory.of(GRAM_WALLET_ITEM_ID, 0, 0, Theme.isCurrentThemeDark() ? R.drawable.settings_wallet_dark : R.drawable.settings_wallet, getString(R.string.WalletAttachMoney), null, balance > 0 ? GramWallet.formatGramsBalance(balance, false) : null));
        return true;
    }

    private void presentSettingFragment(BaseFragment fragment) {
        if (AndroidUtilities.isTablet() && LaunchActivity.instance != null && LaunchActivity.instance.getRightActionBarLayout() != null) {
            final INavigationLayout layout = LaunchActivity.instance.getRightActionBarLayout();
            if (!layout.getFragmentStack().isEmpty()) {
                for (int a = 0; a < layout.getFragmentStack().size() - 1; a++) {
                    layout.removeFragmentFromStack(layout.getFragmentStack().get(0));
                    a--;
                }
                layout.closeLastFragment(false);
            }
            layout.presentFragment(new INavigationLayout.NavigationParams(fragment).setNoAnimation(true).forceRightLayout());
        } else {
            presentFragment(fragment);
        }
    }

    private void onClick(UItem item, View view, int position, float x, float y) {
        if (item.object instanceof TLGen_AttachMenuBot_attachMenuBot) {
            TLGen_AttachMenuBot attachMenuBot = (TLGen_AttachMenuBot) item.object;
            if (attachMenuBot.inactive || attachMenuBot.side_menu_disclaimer_needed) {
                WebAppDisclaimerAlert.show(getContext(), (allowSendMessage) -> {
                    TLMethod_messages_toggleBotInAttachMenu botRequest = new TLMethod_messages_toggleBotInAttachMenu();
                    botRequest.bot = MessagesController.getInstance(currentAccount).getInputUser(attachMenuBot.bot_id);
                    botRequest.enabled = true;
                    botRequest.write_allowed = true;
                    ConnectionsManager.getInstance(currentAccount).sendRequest(botRequest, (response2, error2) -> AndroidUtilities.runOnUIThread(() -> {
                        attachMenuBot.inactive = attachMenuBot.side_menu_disclaimer_needed = false;
                        LaunchActivity.showAttachMenuBot(LaunchActivity.instance, currentAccount, attachMenuBot, null, true);
                        MediaDataController.getInstance(currentAccount).updateAttachMenuBotsInCache();
                    }), ConnectionsManager.RequestFlagInvokeAfter | ConnectionsManager.RequestFlagFailOnServerErrors);
                }, null, null);
            } else {
                LaunchActivity.showAttachMenuBot(LaunchActivity.instance, currentAccount, attachMenuBot, null, true);
            }
            return;
        }
        if (item.instanceOf(AccountCell.Factory.class)) {
            final int account = item.intValue;
            if (LaunchActivity.instance != null) {
                LaunchActivity.instance.switchToAccount(account, true);
            }
            return;
        } else if (item.instanceOf(SettingsSearchCell.Factory.class)) {
            if (item.object instanceof ProfileActivity.SearchAdapter.SearchResult) {
                final ProfileActivity.SearchAdapter.SearchResult r = (ProfileActivity.SearchAdapter.SearchResult) item.object;
                r.open(getParentLayout());
            } else if (item.object instanceof MessagesController.FaqSearchResult) {
                final MessagesController.FaqSearchResult r = (MessagesController.FaqSearchResult) item.object;
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.openArticle, search.faqWebPage, r.url);
            }
            if (item.object != null) {
                search.addRecent(item.object);
            }
            return;
        }
        if (alkuIos && alkuOnClick(item, view)) {
            return;
        }
        switch (item.id) {
            case 100:
                presentSettingFragment(new org.telegram.ui.AlkuGram.AlkuGramSettingsActivity());
                break;
            case 1:
                presentSettingFragment(new UserInfoActivity());
                break;
            case 2:
                presentSettingFragment(new ThemeActivity(ThemeActivity.THEME_TYPE_BASIC));
                break;
            case 3:
                presentSettingFragment(new PrivacySettingsActivity());
                break;
            case 5:
                presentSettingFragment(new NotificationsSettingsActivity());
                break;
            case 6:
                presentSettingFragment(new DataSettingsActivity());
                break;
            case 7:
                presentSettingFragment(new FiltersSetupActivity());
                break;
            case 8:
                presentSettingFragment(new SessionsActivity(0));
                break;
            case 9:
                presentSettingFragment(new LiteModeSettingsActivity());
                break;
            case 10:
                presentSettingFragment(new LanguageSelectActivity());
                break;

            case 11:
                presentSettingFragment(new PremiumPreviewFragment("settings"));
                break;
            case 12:
                presentSettingFragment(new StarsIntroActivity());
                break;
            case 13:
                presentSettingFragment(new TONIntroActivity());
                break;
            case GRAM_WALLET_ITEM_ID:
                presentSettingFragment(new WalletActivity());
                break;
            case 15:
                presentSettingFragment(new PremiumPreviewFragment(PremiumPreviewFragment.FEATURES_BUSINESS, "settings"));
                break;
            case 29:
                presentSettingFragment(ResaleGiftsFragment.createMarket(currentAccount));
                break;
            case 16:
                GiftRecipientSheet.open(BirthdayController.getInstance(UserConfig.selectedAccount).getState());
                break;

            case 17:
                showDialog(AlertsCreator.createSupportAlert(this, resourceProvider));
                break;
            case 18:
                Browser.openUrl(getParentActivity(), LocaleController.getString(R.string.TelegramFaqUrl));
                break;
            case 19:
                Browser.openUrl(getParentActivity(), LocaleController.getString(R.string.PrivacyPolicyUrl));
                break;

            case 20:
                ProfileActivity.sendLogs(getParentActivity(), false);
                break;
            case 21:
                ProfileActivity.sendLogs(getParentActivity(), true);
                break;
            case 22:
                FileLog.cleanupLogs();
                break;
            case 23: {
                if (MessagesController.getInstance(currentAccount).isFrozen()) {
                    AccountFrozenAlert.show(currentAccount);
                } else {
                    Browser.openUrl(getContext(), LocaleController.getString(R.string.TelegramFeaturesUrl));
                }
                break;
            }
        }
    }

    private boolean onLongClick(UItem item, View view, int position, float x, float y) {
        if (item.instanceOf(AccountCell.Factory.class)) {
            // AlkuGram: move an account up or down; the order is kept for every account list
            final int account = item.intValue;
            final int index = accountNumbers.indexOf(account);
            if (index < 0 || accountNumbers.size() < 2) return false;
            final ItemOptions o = ItemOptions.makeOptions(this, view);
            if (index > 0) {
                o.add(R.drawable.msg_go_up, org.telegram.messenger.AlkuGramLang.alkuL("Переместить выше", "Move Up", "上移", "نقل لأعلى"), () -> {
                    if (org.telegram.messenger.AlkuGramAccountOrder.move(account, -1, accountNumbers)) listView.adapter.update(true);
                });
            }
            if (index < accountNumbers.size() - 1) {
                o.add(R.drawable.msg_go_down, org.telegram.messenger.AlkuGramLang.alkuL("Переместить ниже", "Move Down", "下移", "نقل لأسفل"), () -> {
                    if (org.telegram.messenger.AlkuGramAccountOrder.move(account, 1, accountNumbers)) listView.adapter.update(true);
                });
            }
            o.setScrimViewBackground(listView.getClipBackground(view)).show();
            return true;
        }
        if (item.object instanceof TLGen_AttachMenuBot_attachMenuBot) {
            TLGen_AttachMenuBot attachMenuBot = (TLGen_AttachMenuBot) item.object;
            BotWebViewSheet.deleteBot(currentAccount, attachMenuBot.bot_id, () -> listView.adapter.update(true));
            return true;
        }

        if (item.instanceOf(SettingsSearchCell.Factory.class)) {
            String link = null;
            if (item.object instanceof ProfileActivity.SearchAdapter.SearchResult) {
                final ProfileActivity.SearchAdapter.SearchResult r = (ProfileActivity.SearchAdapter.SearchResult) item.object;
                link = r.link;
            } else if (item.object instanceof MessagesController.FaqSearchResult) {
                final MessagesController.FaqSearchResult r = (MessagesController.FaqSearchResult) item.object;
                link = r.url;
            }
            if (!TextUtils.isEmpty(link)) {
                final String finalLink = link;
                ItemOptions.makeOptions(this, view)
                    .add(R.drawable.msg_link2, getString(R.string.CopyLink), () -> {
                        AndroidUtilities.addToClipboard(finalLink);
                        BulletinFactory.of(this).createCopyLinkBulletin().show();
                    })
                    .setScrimViewBackground(listView.getClipBackground(view))
                    .show();
                return true;
            }
        }
        return false;
    }

    public String getVersionName() {
        try {
            PackageInfo pInfo = ApplicationLoader.applicationContext.getPackageManager().getPackageInfo(ApplicationLoader.applicationContext.getPackageName(), 0);
            int code = pInfo.versionCode / 10;
            String abi = "";
            switch (pInfo.versionCode % 10) {
                case 1:
                case 2:
                    abi = "store bundled " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                    break;
                default:
                case 9:
                    if (ApplicationLoader.isStandaloneBuild()) {
                        abi = "direct " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                    } else {
                        abi = "universal " + Build.CPU_ABI + " " + Build.CPU_ABI2;
                    }
                    break;
            }
            return formatString(R.string.TelegramVersion, String.format(Locale.US, "v%s (%d)\n%s", pInfo.versionName, code, abi));
        } catch (Exception e) {
            FileLog.e(e);
        }
        return null;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }
    @Override
    public boolean drawEdgeNavigationBar() {
        return false;
    }

    private int navigationBarHeight;
    private int additionNavigationBarHeight;

    @NonNull
    private WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
        final Insets systemInsets = AndroidUtilities.getDefaultWindowInsets(insets, false);
        navigationBarHeight = systemInsets.bottom;
        skinInsetTop = systemInsets.top;
        applySkinInsets();
        updateActionBarFadeHeight(systemInsets.top);
        BaseFragmentSimpleGlass.setListViewParams(listView, systemInsets.top, systemInsets.bottom, dp(12), additionNavigationBarHeight);
        if (alkuIos) listView.setPadding(listView.getPaddingLeft(), 0, listView.getPaddingRight(), listView.getPaddingBottom()); // AlkuGram iOS: the header is in the list
        return WindowInsetsCompat.CONSUMED;
    }

    public static class AccountCell extends LinearLayout implements Theme.Colorable {

        private final Theme.ResourcesProvider resourcesProvider;
        private AvatarDrawable avatarDrawable;
        private BackupImageView avatarView;
        private SimpleTextView textView;
        private TextView counterView;
        private ImageView arrowView;

        private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable botDrawable;
        private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable emojiStatusDrawable;

        public AccountCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;

            setOrientation(HORIZONTAL);

            avatarDrawable = new AvatarDrawable();
            avatarView = new BackupImageView(context);
            avatarView.setRoundRadius(dp(14));

            textView = new SimpleTextView(context);
            textView.setTextSize(15);
            textView.setTypeface(AndroidUtilities.bold());
            ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);

            botDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(textView, dp(24), AnimatedEmojiDrawable.CACHE_TYPE_EMOJI_STATUS);
            emojiStatusDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(textView, dp(24), AnimatedEmojiDrawable.CACHE_TYPE_EMOJI_STATUS);
            textView.addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(@NonNull View v) {
                    botDrawable.attach();
                    emojiStatusDrawable.attach();
                }

                @Override
                public void onViewDetachedFromWindow(@NonNull View v) {
                    botDrawable.detach();
                    emojiStatusDrawable.detach();
                }
            });

            counterView = new TextView(context);
            counterView.setPadding(dp(6.66f), 0, dp(6.66f), 0);
            counterView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
            counterView.setTypeface(AndroidUtilities.bold());
            counterView.setGravity(Gravity.CENTER);
            ThemeBind.textColor(counterView, Theme.key_featuredStickers_buttonText, resourcesProvider);
            ThemeBind.fillBackground(counterView, Theme.createRoundRectDrawable(dp(10), Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider)), ThemeBind.of(Theme.key_featuredStickers_addButton), resourcesProvider);

            arrowView = new ImageView(context);
            arrowView.setImageResource(R.drawable.msg_arrowright);
            arrowView.setScaleType(ImageView.ScaleType.CENTER);
            ThemeBind.colorFilter(arrowView, Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider, PorterDuff.Mode.SRC_IN);

            if (LocaleController.isRTL) {
                textView.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
                arrowView.setScaleX(-1);

                addView(arrowView, LayoutHelper.createLinear(24, 24, 0, Gravity.CENTER_VERTICAL | Gravity.LEFT, 12, 0, 0, 0));
                addView(counterView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 20, 0, Gravity.CENTER_VERTICAL, 0, 0, 0, 0));
                addView(textView, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, Gravity.FILL, 18, 0, 0, 0));
                addView(avatarView, LayoutHelper.createLinear(28, 28, Gravity.CENTER_VERTICAL | Gravity.RIGHT, 18, 0, 18, 0));

            } else {
                textView.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);

                addView(avatarView, LayoutHelper.createLinear(28, 28, Gravity.CENTER_VERTICAL | Gravity.LEFT, 18, 0, 18, 0));
                addView(textView, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f, Gravity.FILL, 0, 0, 18, 0));
                addView(counterView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 20, 0, Gravity.CENTER_VERTICAL, 0, 0, 0, 0));
                addView(arrowView, LayoutHelper.createLinear(24, 24, 0, Gravity.CENTER_VERTICAL | Gravity.RIGHT, 0, 0, 12, 0));
            }
        }

        private int lastArrowColor;

        @Override
        public void updateColors() {
            textView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            Theme.setDrawableColor(counterView.getBackground(), Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider));
            counterView.invalidate();
            final int arrowColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider);
            if (arrowColor != lastArrowColor || arrowView.getColorFilter() == null) {
                lastArrowColor = arrowColor;
                arrowView.setColorFilter(new PorterDuffColorFilter(arrowColor, PorterDuff.Mode.SRC_IN));
            }
            emojiStatusDrawable.setColor(Theme.getColor(Theme.key_profile_verifiedBackground, resourcesProvider));
            updateBotDrawableColor();
        }

        private void updateBotDrawableColor() {
            try {
                if (botDrawable != null) {
                    botDrawable.setColor(Theme.getColor(Theme.key_profile_verifiedBackground, resourcesProvider));
                    if (textView != null) {
                        textView.invalidate();
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }

        @Override
        public void addColorKeys(HashSet<Integer> colors) {
            colors.add(Theme.key_profile_verifiedBackground);
        }

        public void set(int account) {
            final TLGen_User user = org.telegram.messenger.AlkuGramLarp.apply(account, UserConfig.getInstance(account).getCurrentUser()); // AlkuGram: LARP

            avatarDrawable.setInfo(account, user);
            avatarView.getImageReceiver().setCurrentAccount(account);
            avatarView.setForUserOrChat(user, avatarDrawable);
            textView.setText(UserObject.getUserName(user));

            botDrawable.setCurrentAccount(account);
            emojiStatusDrawable.setCurrentAccount(account);

            botDrawable.setColor(Theme.getColor(Theme.key_profile_verifiedBackground, resourcesProvider));
            if (user != null && user.bot_verification_icon != 0) {
                botDrawable.set(user.bot_verification_icon, false);
            } else {
                botDrawable.set((Drawable) null, false);
            }
            final Long emojiStatusId = UserObject.getEmojiStatusDocumentId(user);
            emojiStatusDrawable.setColor(Theme.getColor(Theme.key_profile_verifiedBackground, resourcesProvider));
            if (emojiStatusId != null) {
                emojiStatusDrawable.set(emojiStatusId, false);
            } else if (user != null && user.premium) {
                emojiStatusDrawable.set(getContext().getResources().getDrawable(R.drawable.msg_premium_liststar).mutate(), false);
            } else {
                emojiStatusDrawable.set((Drawable) null, false);
            }
            textView.setLeftDrawable(!botDrawable.isEmpty() ? botDrawable : null);
            textView.setRightDrawable(!emojiStatusDrawable.isEmpty() ? emojiStatusDrawable : null);

            int counter = MessagesStorage.getInstance(account).getMainUnreadCount();
            counterView.setVisibility(counter > 0 ? View.VISIBLE : View.GONE);
            counterView.setText(LocaleController.formatNumber(counter, ','));
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(48), MeasureSpec.EXACTLY)
            );
        }

        public static class Factory extends UItem.UItemFactory<AccountCell> {
            static { setup(new Factory()); }

            @Override
            public AccountCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return new AccountCell(context, resourcesProvider);
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((AccountCell) view).set(item.intValue);
            }

            public static UItem of(int id, int account) {
                final UItem item = UItem.ofFactory(AccountCell.Factory.class);
                item.id = id;
                item.intValue = account;
                return item;
            }

            @Override
            public boolean equals(UItem a, UItem b) {
                return a.id == b.id;
            }

            @Override
            public boolean contentsEquals(UItem a, UItem b) {
                return a.intValue == b.intValue;
            }
        }
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (simpleActionBar.isSearchFieldVisible()) {
            if (invoked) simpleActionBar.closeSearchField();
            return false;
        }
        return super.onBackPressed(invoked);
    }

    public static class SettingCell extends LinearLayout implements Theme.Colorable {

        private final Theme.ResourcesProvider resourcesProvider;
        private final Background iconBackground;
        private final FrameLayout iconLayout;
        private final ImageView iconView;
        private final LinearLayout textLayout;
        private final TextView titleView;
        private final TextView subtitleView;
        private final TextView valueView;
        private final boolean mini;
        /** AlkuGram "Дизайн iOS": single-line 52dp rows, 30dp icons, grey value and a chevron, inset dividers. */
        private final boolean ios;
        private ImageView chevronView;
        private boolean needDivider;
        private boolean hasBackground = true;

        public SettingCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            this(context, resourcesProvider, false);
        }

        public SettingCell(Context context, Theme.ResourcesProvider resourcesProvider, boolean mini) {
            super(context);

            this.resourcesProvider = resourcesProvider;
            this.mini = mini;
            this.ios = org.telegram.messenger.AlkuGramConfig.iosDesign && !mini;
            setOrientation(HORIZONTAL);
            setWillNotDraw(!ios);

            iconLayout = new FrameLayout(context);
            iconLayout.setBackground(iconBackground = new Background());

            iconView = new ImageView(context);
            iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iconLayout.addView(iconView, LayoutHelper.createFrame(ios ? 22 : 24, ios ? 22 : 24, Gravity.CENTER));
            iconBackground.ios = ios;

            textLayout = new LinearLayout(context);
            textLayout.setOrientation(VERTICAL);

            titleView = new TextView(context);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, ios ? 17 : 16);
            textLayout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 0));

            subtitleView = new TextView(context);
            subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            textLayout.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

            valueView = new TextView(context);
            valueView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, ios ? 17 : 16);
            if (ios) {
                chevronView = new ImageView(context);
                chevronView.setScaleType(ImageView.ScaleType.CENTER);
                chevronView.setImageResource(R.drawable.alkugram_ios_chevron);
            }
            if (ios && !LocaleController.isRTL) {
                addView(iconLayout, LayoutHelper.createLinear(30, 30, Gravity.CENTER_VERTICAL | Gravity.LEFT, 16, 0, 0, 0));
                addView(textLayout, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL, 16, 0, 8, 0));
                addView(valueView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 0, 0, 10, 0));
                addView(chevronView, LayoutHelper.createLinear(8, 14, Gravity.CENTER_VERTICAL, 0, 0, 16, 0));
            } else if (LocaleController.isRTL) {
                addView(valueView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 20, 0, 0, 0));
                addView(textLayout, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL, 20, 0, mini ? 12 : 18, 0));
                addView(iconLayout, LayoutHelper.createLinear(28, 28, Gravity.CENTER_VERTICAL | Gravity.RIGHT, 0, 0, mini ? 9 : 18, 0));
            } else {
                addView(iconLayout, LayoutHelper.createLinear(28, 28, Gravity.CENTER_VERTICAL | Gravity.LEFT, mini ? 9 : 18, 0, 0, 0));
                addView(textLayout, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL,  mini ? 12 : 18, 0, 20, 0));
                addView(valueView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 0, 0, 20, 0));
            }
            updateColors();
        }

        @Override
        public void updateColors() {
            titleView.setTextColor(ios && action ? Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, resourcesProvider) : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            subtitleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
            valueView.setTextColor(Theme.getColor(ios ? Theme.key_windowBackgroundWhiteGrayText : Theme.key_windowBackgroundWhiteBlueText, resourcesProvider));
            if (chevronView != null) {
                chevronView.setColorFilter(new android.graphics.PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider), android.graphics.PorterDuff.Mode.SRC_IN));
            }
            iconBackground.setDrawBorder(hasBackground && (resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark()));
        }
        @Override
        public void addColorKeys(HashSet<Integer> colors) {
            colors.add(Theme.key_windowBackgroundWhiteBlackText);
            colors.add(Theme.key_windowBackgroundWhiteGrayText);
            colors.add(Theme.key_windowBackgroundWhiteBlueText);
        }

        private boolean twoLines;

        public void set(
            int iconColorTop, int iconColorBottom, int icon,
            CharSequence title,
            CharSequence subtitle,
            CharSequence value
        ) {
            hasBackground = iconColorTop != 0 || iconColorBottom != 0;
            iconLayout.setVisibility(icon != 0 ? View.VISIBLE : View.GONE);
            titleView.setTranslationX(icon == 0 ? dp(2) : 0);
            subtitleView.setTranslationX(icon == 0 ? dp(2) : 0);

            iconBackground.setColor(iconColorTop, iconColorBottom);
            iconView.setImageResource(icon);
            titleView.setText(title);
            subtitleView.setVisibility((twoLines = !ios && !TextUtils.isEmpty(subtitle)) ? View.VISIBLE : View.GONE);
            subtitleView.setText(subtitle);
            setValue(value);
            updateColors();
        }

        public void setValue(CharSequence value) {
            valueView.setVisibility(!TextUtils.isEmpty(value) ? View.VISIBLE : View.GONE);
            valueView.setText(value);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(
                MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dp(mini ? 44 : ios ? 52 : twoLines ? 60 : 50), MeasureSpec.EXACTLY)
            );
        }

        private boolean action;

        public void setAction(boolean action) {
            this.action = action;
            if (!ios) {
                return;
            }
            final int accent = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText, resourcesProvider);
            iconLayout.setBackground(action ? null : iconBackground);
            iconView.setColorFilter(new PorterDuffColorFilter(action ? accent : Color.WHITE, PorterDuff.Mode.SRC_IN));
            titleView.setTextColor(action ? accent : Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            if (chevronView != null) {
                chevronView.setVisibility(action ? View.GONE : View.VISIBLE);
            }
        }

        public void setNeedDivider(boolean divider) {
            if (needDivider != divider) {
                needDivider = divider;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (ios && needDivider) {
                // iOS: the separator starts under the title, after the icon.
                final float left = iconLayout.getVisibility() == View.VISIBLE ? textLayout.getLeft() : dp(16);
                canvas.drawLine(left, getHeight() - 1, getWidth(), getHeight() - 1, Theme.getThemePaint(Theme.key_paint_divider, resourcesProvider));
            }
        }

        public static class Background extends Drawable {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private LinearGradient gradient, strokeGradient;
            private final Matrix matrix = new Matrix();

            public Background() {
                strokePaint.setStyle(Paint.Style.STROKE);
                strokeGradient = new LinearGradient(0, 0, 0, dp(28), new int[] { 0x4dffffff, 0, 0x1affffff }, new float[] { 0, 0.5f, 1 }, Shader.TileMode.CLAMP);
                strokePaint.setShader(strokeGradient);
            }

            public void setColor(int topColor, int bottomColor) {
                // AlkuGram (iOS 311): Settings icons go gray in the black-and-white theme.
                topColor = org.telegram.messenger.AlkuGramMonochrome.iconColor(topColor);
                bottomColor = org.telegram.messenger.AlkuGramMonochrome.iconColor(bottomColor);
                gradient = new LinearGradient(0, 0, 0, dp(28), new int[] { topColor, bottomColor }, new float[] { 0, 1 }, Shader.TileMode.CLAMP);
                paint.setShader(gradient);
            }

            private boolean border;
            boolean ios;
            public void setDrawBorder(boolean drawBorder) {
                this.border = drawBorder;
            }

            @Override
            public void draw(@NonNull Canvas canvas) {
                final float r = dp(ios ? 8 : 10);
                AndroidUtilities.rectTmp.set(getBounds());
                matrix.reset();
                matrix.postTranslate(AndroidUtilities.rectTmp.left, AndroidUtilities.rectTmp.top);
                canvas.drawRoundRect(AndroidUtilities.rectTmp, r, r, paint);

                if (border) {
                    final float sw = dp(1);
                    strokePaint.setStrokeWidth(sw);
                    matrix.reset();
                    matrix.postTranslate(AndroidUtilities.rectTmp.left, AndroidUtilities.rectTmp.top);
                    AndroidUtilities.rectTmp.inset(sw / 2.0f, sw / 2.0f);
                    canvas.drawRoundRect(AndroidUtilities.rectTmp, r, r, strokePaint);
                }
            }

            @Override
            public void setAlpha(int alpha) {}
            @Override
            public void setColorFilter(@Nullable ColorFilter colorFilter) {}
            @Override
            public int getOpacity() {
                return PixelFormat.TRANSPARENT;
            }
        }

        public static class Factory extends UItem.UItemFactory<SettingCell> {
            static { setup(new Factory()); }

            @Override
            public SettingCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return new SettingCell(context, resourcesProvider);
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                int iconColorTop    = (int) item.longValue;
                int iconColorBottom = (int) (item.longValue >>> 32);
                ((SettingCell) view).set(
                    iconColorTop, iconColorBottom, item.iconResId,
                    item.text,
                    item.subtext,
                    item.textValue
                );
                ((SettingCell) view).setNeedDivider(divider);
                ((SettingCell) view).setAction(item.accent);
            }

            public static UItem of(int id, int iconColorTop, int iconColorBottom, int icon, CharSequence title) {
                return of(id, iconColorTop, iconColorBottom, icon, title, null, null);
            }
            public static UItem of(int id, int iconColorTop, int iconColorBottom, int icon, CharSequence title, CharSequence subtitle) {
                return of(id, iconColorTop, iconColorBottom, icon, title, subtitle, null);
            }
            public static UItem of(int id, int iconColorTop, int iconColorBottom, int icon, CharSequence title, CharSequence subtitle, CharSequence value) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.id = id;
                item.iconResId = icon;
                item.text = title;
                item.subtext = subtitle;
                item.textValue = value;
                item.longValue = ((long) iconColorBottom << 32) | (iconColorTop & 0xFFFFFFFFL);
                return item;
            }

            /** iOS: an accent action row with a plain line icon and no chevron. */
            public static UItem ofAction(int id, int icon, CharSequence title) {
                final UItem item = of(id, 0, 0, icon, title, null, null);
                item.accent = true;
                return item;
            }

            public static UItem ofBot(TLGen_AttachMenuBot attachMenuBot, int iconColorTop, int iconColorBottom, int icon) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.id = Long.hashCode(attachMenuBot.bot_id);
                item.object = attachMenuBot;
                item.iconResId = icon;
                item.text = attachMenuBot.short_name;
                item.longValue = ((long) iconColorBottom << 32) | (iconColorTop & 0xFFFFFFFFL);
                return item;
            }
        }
    }

    public static class SuggestionCell extends LinearLayout implements Theme.Colorable {

        private final Theme.ResourcesProvider resourcesProvider;
        private LinkSpanDrawable.LinksTextView titleView;
        private LinkSpanDrawable.LinksTextView textView;
        private ButtonWithCounterView no, yes;

        public SuggestionCell(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;

            setOrientation(VERTICAL);

            titleView = TextHelper.makeLinkTextView(context, 15, Theme.key_windowBackgroundWhiteBlackText, true, resourcesProvider);
            titleView.setGravity(Gravity.CENTER);
            addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.FILL_HORIZONTAL | Gravity.TOP, 32, 20, 32, 0));

            textView = TextHelper.makeLinkTextView(context, 13, Theme.key_windowBackgroundWhiteBlackText, false, resourcesProvider);
            textView.setGravity(Gravity.CENTER);
            addView(textView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.FILL_HORIZONTAL | Gravity.TOP, 32, 9.33f, 32, 0));

            final LinearLayout buttons = new LinearLayout(context);
            buttons.setOrientation(HORIZONTAL);

            no = new ButtonWithCounterView(context, resourcesProvider).setRound();
            yes = new ButtonWithCounterView(context, resourcesProvider).setRound();
            buttons.addView(no, LayoutHelper.createLinear(0, 42, 1f, Gravity.FILL_VERTICAL, 0, 0, 12, 0));
            buttons.addView(yes, LayoutHelper.createLinear(0, 42, 1f, Gravity.FILL_VERTICAL, 0, 0, 0, 0));

            addView(buttons, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.FILL_HORIZONTAL | Gravity.TOP, 24, 18, 24, 16));
        }

        public void updateColors() {
            titleView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
            textView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
        }
        @Override
        public void addColorKeys(HashSet<Integer> colors) {
            colors.add(Theme.key_windowBackgroundWhiteBlackText);
        }

        public void set(
            CharSequence title,
            CharSequence text,
            CharSequence noText, View.OnClickListener noListener,
            CharSequence yesText, View.OnClickListener yesListener
        ) {
            titleView.setText(Emoji.replaceEmoji(title, titleView.getPaint().getFontMetricsInt(), false));
            textView.setText(Emoji.replaceEmoji(text, textView.getPaint().getFontMetricsInt(), false));
            no.setVisibility(TextUtils.isEmpty(noText) ? View.GONE : View.VISIBLE);
            no.setText(noText);
            no.setOnClickListener(noListener);
            yes.setText(yesText);
            yes.setOnClickListener(yesListener);
        }

        public static class Factory extends UItem.UItemFactory<SuggestionCell> {
            static { setup(new Factory()); }

            @Override
            public SuggestionCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                return new SuggestionCell(context, resourcesProvider);
            }

            @Override
            public boolean isClickable() {
                return false;
            }

            @Override
            public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
                ((SuggestionCell) view).set(
                    item.text, item.subtext,
                    item.textValue, item.clickCallback,
                    item.animatedText, item.clickCallback2
                );
            }

            public static UItem of(
                CharSequence title,
                CharSequence text,
                CharSequence noText, View.OnClickListener noListener,
                CharSequence yesText, View.OnClickListener yesListener
            ) {
                final UItem item = UItem.ofFactory(Factory.class);
                item.text = title;
                item.subtext = text;
                item.textValue = noText;
                item.clickCallback = noListener;
                item.animatedText = yesText;
                item.clickCallback2 = yesListener;
                return item;
            }
        }
    }

    // avatar image updater

    int avatarUploadingRequest = -1;

    @Override
    public void didUploadPhoto(final TLGen_InputFile photo, final TLGen_InputFile video, double videoStartTimestamp, String videoPath, TLRPC.PhotoSize bigSize, final TLRPC.PhotoSize smallSize, boolean isVideo, TLRPC.VideoSize emojiMarkup) {
        AndroidUtilities.runOnUIThread(() -> {
            if (photo != null || video != null || emojiMarkup != null) {
                if (avatar == null) {
                    return;
                }
                // a video avatar's preview is made again from the converted video, its first files are deleted
                if (smallSize != null) {
                    avatar = smallSize.location;
                }
                if (bigSize != null) {
                    avatarBig = bigSize.location;
                }
                final TLMethod_photos_uploadProfilePhoto req = new TLMethod_photos_uploadProfilePhoto();
                if (photo != null) {
                    req.file = photo;
                    req.flags |= 1;
                }
                if (video != null) {
                    req.video = video;
                    req.flags |= 2;
                    req.video_start_ts = videoStartTimestamp;
                    req.flags |= 4;
                }
                if (emojiMarkup != null) {
                    req.video_emoji_markup = emojiMarkup;
                    req.flags |= 16;
                }
                avatarUploadingRequest = getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                    avatarUploadingRequest = -1;
                    if (error == null) {
                        TLGen_User user = getMessagesController().getUser(getUserConfig().getClientUserId());
                        if (user == null) {
                            user = getUserConfig().getCurrentUser();
                            if (user == null) {
                                return;
                            }
                            getMessagesController().putUser(user, false);
                        } else {
                            getUserConfig().setCurrentUser(user);
                        }

                        final TLGen_photos_Photo photos_photo = (TLGen_photos_Photo) response;
                        final ArrayList<TLRPC.PhotoSize> sizes = photos_photo.photo.sizes;
                        final TLRPC.PhotoSize small = FileLoader.getClosestPhotoSizeWithSize(sizes, 150);
                        final TLRPC.PhotoSize big = FileLoader.getClosestPhotoSizeWithSize(sizes, 800);
                        final TLRPC.VideoSize videoSize = photos_photo.photo.video_sizes.isEmpty() ? null : FileLoader.getClosestVideoSizeWithSize(photos_photo.photo.video_sizes, 1000);
                        user.photo = new TLRPC.TL_userProfilePhoto();
                        user.photo.photo_id = photos_photo.photo.id;
                        if (small != null) {
                            user.photo.photo_small = small.location;
                        }
                        if (big != null) {
                            user.photo.photo_big = big.location;
                        }

                        if (small != null && avatar != null) {
                            final File destFile = FileLoader.getInstance(currentAccount).getPathToAttach(small, true);
                            final File src = FileLoader.getInstance(currentAccount).getPathToAttach(avatar, true);
                            src.renameTo(destFile);
                            final String oldKey = avatar.volume_id + "_" + avatar.local_id + "@90_90";
                            final String newKey = small.location.volume_id + "_" + small.location.local_id + "@90_90";
                            ImageLoader.getInstance().replaceImageInCache(oldKey, newKey, ImageLocation.getForUserOrChat(currentAccount, user, ImageLocation.TYPE_SMALL), false);
                        }

                        if (videoSize != null && videoPath != null) {
                            final File destFile = FileLoader.getInstance(currentAccount).getPathToAttach(videoSize, "mp4", true);
                            final File src = new File(videoPath);
                            src.renameTo(destFile);
                        } else if (big != null && avatarBig != null) {
                            final File destFile = FileLoader.getInstance(currentAccount).getPathToAttach(big, true);
                            final File src = FileLoader.getInstance(currentAccount).getPathToAttach(avatarBig, true);
                            src.renameTo(destFile);
                        }
                        getMessagesController().getDialogPhotos(user.id).addPhotoAtStart(((TLGen_photos_Photo) response).photo);
                        final ArrayList<TLGen_User> users = new ArrayList<>();
                        users.add(user);
                        getMessagesStorage().putUsersAndChats(users, null, false, true);
                        final TLGen_UserFull userFull = getMessagesController().getUserFull(getUserConfig().getClientUserId());
                        if (userFull != null) {
                            userFull.profile_photo = photos_photo.photo;
                            getMessagesStorage().updateUserInfo(userFull, false);
                        }

                        setInfo(user);
                    }

                    avatar = null;
                    avatarBig = null;
                    showAvatarProgress(false, true);
                    getNotificationCenter().postNotificationName(NotificationCenter.updateInterfaces, MessagesController.UPDATE_MASK_ALL);
                    getNotificationCenter().postNotificationName(NotificationCenter.mainUserInfoChanged);
                    getUserConfig().saveConfig(true);
                }));
            } else {
                avatar = smallSize.location;
                avatarBig = bigSize.location;
                avatarView.setImage(ImageLocation.getForLocal(avatar), "90_90", avatarDrawable, null);
                showAvatarProgress(true, false);
            }
            simpleActionBar.createMenu().requestLayout();
        });
    }

    private void showAvatarProgress(boolean show, boolean animated) {
        if (avatarProgressView == null) {
            return;
        }
        if (avatarAnimation != null) {
            avatarAnimation.cancel();
            avatarAnimation = null;
        }
        if (animated) {
            avatarAnimation = new AnimatorSet();
            if (show) {
                avatarProgressView.setVisibility(View.VISIBLE);
                avatarAnimation.playTogether(ObjectAnimator.ofFloat(avatarProgressView, View.ALPHA, 1.0f));
            } else {
                avatarAnimation.playTogether(ObjectAnimator.ofFloat(avatarProgressView, View.ALPHA, 0.0f));
            }
            avatarAnimation.setDuration(180);
            avatarAnimation.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (avatarAnimation == null || avatarProgressView == null) {
                        return;
                    }
                    if (!show) {
                        avatarProgressView.setVisibility(View.INVISIBLE);
                    }
                    avatarAnimation = null;
                }

                @Override
                public void onAnimationCancel(Animator animation) {
                    avatarAnimation = null;
                }
            });
            avatarAnimation.start();
        } else {
            if (show) {
                avatarProgressView.setAlpha(1.0f);
                avatarProgressView.setVisibility(View.VISIBLE);
            } else {
                avatarProgressView.setAlpha(0.0f);
                avatarProgressView.setVisibility(View.INVISIBLE);
            }
        }
    }

    @Override
    public void onUploadProgressChanged(float progress) {
        if (avatarProgressView == null) {
            return;
        }
        avatarProgressView.setProgress(progress);
//        avatarsViewPager.setUploadProgress(uploadingImageLocation, progress);
    }

    @Override
    public void didStartUpload(boolean fromAvatarConstructor, boolean isVideo) {
        if (avatarProgressView == null) {
            return;
        }
        avatarProgressView.setProgress(0.0f);
    }



    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == ANIMATOR_ID_SEARCH_PAGE_VISIBLE) {
            checkUi_menuItems();
        }
    }

    private boolean leftButtonIsBack = true;

    private void checkUi_menuItems() {
        if (!hasMainTabs) {
            if (skinned) {
                alkuQrButton.setVisibility(View.GONE); // the back button is there
                alkuEditButton.setVisibility(simpleActionBar.isSearchFieldVisible() ? View.GONE : View.VISIBLE);
            }
            return;
        }
        // the main tab has no back: the left button is the QR code, turning into back while the search is open
        // (the bar swaps the icons inside the glass circle, so the title does not move)
        final boolean back = simpleActionBar.isSearchFieldVisible();
        if (alkuQrButton != null || skinPage != null) {
            // AlkuGram iOS header: our QR circle in the header; the bar shows only "back" while searching.
            if (back != leftButtonIsBack) {
                leftButtonIsBack = back;
                if (back) {
                    simpleActionBar.setBackButtonImageAnimated(R.drawable.ic_ab_back);
                } else {
                    simpleActionBar.setBackButtonDrawable(null);
                }
                simpleActionBar.setBackButtonContentDescription(getString(R.string.AccDescrGoBack));
            }
            if (alkuQrButton != null) {
                if (skinned) {
                    alkuEditButton.setVisibility(back ? View.GONE : View.VISIBLE);
                }
                alkuQrButton.setVisibility(back ? View.GONE : View.VISIBLE);
            }
            return;
        }
        if (back != leftButtonIsBack) {
            leftButtonIsBack = back;
            simpleActionBar.setBackButtonImageAnimated(back ? R.drawable.ic_ab_back : R.drawable.outline_header_qr_24);
            simpleActionBar.setBackButtonContentDescription(getString(back ? R.string.AccDescrGoBack : R.string.QrCode));
        }
    }


    /* Blur */

    @Override
    public GlassSourceRenderNode getGlassSource() {
        return getBaseSimpleGlass().getGlassSource();
    }

    @Override
    public GlassSourceRenderNode getFrostedGlassSource() {
        return getBaseSimpleGlass().getFrostedGlassSource();
    }

    @Override
    public void onParentScrollToTop() {
        if (skinPage != null) {
            skinPage.scrollToTop();
            return;
        }
        listView.smoothScrollToPosition(0);
    }

    @Override
    public boolean isSwipeBackEnabled(MotionEvent event) {
        if (alkuGiftsFront != null && event != null && alkuGiftsFront.claimsTouch(event.getRawX(), event.getRawY())) {
            return false; // a sideways drag there spins or throws the gifts
        }
        return !animatorSearchPageVisible.getValue();
    }

    @Override
    public boolean canParentTabsSlide(MotionEvent ev, boolean forward) {
        return isSwipeBackEnabled(ev);
    }

    @Override
    protected boolean useFadeDrawableForActionBar() {
        return false;
    }

    @Nullable
    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    // region AlkuGram: the settings screen of a skin (AlkuGramSkins)

    private org.telegram.ui.AlkuGram.AlkuGramSkinPage skinPage;
    private int skinInsetTop;
    /** The skin whose page failed: this screen stays Java until another skin is chosen. */
    private String skinFailedId;
    /** The rows the page shows now, by the names it opens them with: it can open nothing else. */
    private final HashMap<String, UItem> skinRows = new HashMap<>();
    private UItem skinNotice;
    private SuggestionCell skinNoticeCell;
    private View skinAvatar;
    private final org.telegram.ui.AlkuGram.AlkuGramSkins.Listener skinListener = id -> {
        skinFailedId = null;
        if (contentView == null || getContext() == null || LaunchActivity.instance == null) {
            return;
        }
        if (skinned != (skinToShow(getContext()) != null)) {
            // the header has other sizes and buttons: this screen, under the settings of the appearance, is built anew
            LaunchActivity.instance.rebuildAllFragments(false);
        } else {
            updateSkin();
        }
    };

    private org.telegram.ui.AlkuGram.AlkuGramSkins.Skin skinToShow(Context context) {
        final org.telegram.ui.AlkuGram.AlkuGramSkins.Skin skin = org.telegram.ui.AlkuGram.AlkuGramSkinPage.skinFor(context, "settings");
        return skin == null || skin.id.equals(skinFailedId) ? null : skin;
    }

    private int avatarSizeDp() {
        return skinned ? 100 : 90;
    }

    /** Shows the chosen skin's page over the Java list, or takes it away. */
    private void updateSkin() {
        if (contentView == null || listView == null || getContext() == null) {
            return;
        }
        // a screen built without a skin gets one with its next view
        final org.telegram.ui.AlkuGram.AlkuGramSkins.Skin skin = skinned ? skinToShow(getContext()) : null;
        final org.telegram.ui.AlkuGram.AlkuGramSkinPage old = skinPage;
        if (skin == null ? old == null : old != null && old.skin.id.equals(skin.id) && old.skin.version == skin.version) {
            return;
        }
        if (old != null) {
            skinPage = null;
            old.close();
            contentView.removeView(old);
            skinAvatar = null;
        }
        if (skin != null) {
            final org.telegram.ui.AlkuGram.AlkuGramSkinPage page = new org.telegram.ui.AlkuGram.AlkuGramSkinPage(getContext(), skin, this, alkuBackdrop != null ? alkuBackdrop : getResourceProvider());
            page.setClipChildren(false); // the header's cover goes on above it in the overscroll
            try {
                page.open("settings");
                skinPage = page;
                contentView.addView(page, contentView.indexOfChild(listView) + 1, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                applySkinInsets();
            } catch (Exception e) {
                FileLog.e(e);
                page.close();
                skinFailedId = skin.id;
            }
        }
        if (skinPage != null) {
            final View page = skinPage;
            getBaseSimpleGlass().setCapture((canvas, position) -> org.telegram.ui.Components.blur3.utils.Blur3Utils.captureRelativeParent((c, p) -> page.draw(c), canvas, position, page, contentView));
            getBaseSimpleGlass().setClipView(page);
        } else {
            getBaseSimpleGlass().setCapture((canvas, position) -> org.telegram.ui.Components.blur3.utils.Blur3Utils.captureRelativeParent(listView, canvas, position, listView, contentView));
            getBaseSimpleGlass().setClipView(listView);
        }
        listView.adapter.update(false); // the header moves between the list and the page
        applySkinVisible();
        leftButtonIsBack = !simpleActionBar.isSearchFieldVisible(); // the left button changes with the header
        checkUi_menuItems();
        updateActionBarVisible(true, false);
        contentView.invalidate();
    }

    /** The search is the Java list in every skin. */
    private void applySkinVisible() {
        final boolean page = skinPage != null && !animatorSearchPageVisible.getValue();
        if (skinPage != null) {
            skinPage.setVisibility(page ? View.VISIBLE : View.INVISIBLE);
        }
        final int java = page ? View.INVISIBLE : View.VISIBLE;
        listView.setVisibility(java);
        avatarGooey.setVisibility(skinPage == null || page ? View.VISIBLE : View.INVISIBLE);
        cameraButton.setVisibility(alkuIos ? View.GONE : View.VISIBLE);
        final boolean buttons = skinPage == null && !alkuIos;
        if (!animatorSearchPageVisible.getValue()) {
            searchItem.setVisibility(buttons ? View.VISIBLE : View.GONE);
        }
        otherItem.setVisibility(buttons ? View.VISIBLE : View.GONE);
        alkuUpdateBackdrop();
        alkuUpdateBarName(simpleActionBar.getTitlesAlpha());
    }

    private void applySkinInsets() {
        if (skinPage != null) {
            skinPage.setInsets(skinInsetTop, navigationBarHeight + additionNavigationBarHeight + dp(12), hasMainTabs);
        }
    }

    private void refreshSkin() {
        if (skinPage != null) {
            skinPage.refresh();
        }
    }

    @Override
    public Map<String, Object> skinProfile() {
        final TLGen_User user = org.telegram.messenger.AlkuGramLarp.apply(currentAccount, getUserConfig().getCurrentUser());
        final StringBuilder line = new StringBuilder();
        if (user != null && !TextUtils.isEmpty(user.phone)) {
            line.append(PhoneFormat.getInstance().format("+" + user.phone));
        }
        final String username = UserObject.getPublicUsername(user);
        if (username != null) {
            line.append(line.length() > 0 ? " • @" : "@").append(username);
        }
        final HashMap<String, Object> profile = new HashMap<>();
        profile.put("name", user == null ? "" : String.valueOf(UserObject.getUserName(user)));
        profile.put("line", line.toString());
        profile.put("status", UserObject.getEmojiStatusDocumentId(user) != null);
        return profile;
    }

    @Override
    public List<Object> skinSettings() {
        final ArrayList<UItem> items = new ArrayList<>();
        // no AlkuGram row, as on iPhone: its settings open from the logo in Chats
        fillContent(items, true);
        // iPhone: My Profile, then Money
        for (int i = 0; i + 2 < items.size(); ++i) {
            if (items.get(i).id == GRAM_WALLET_ITEM_ID && items.get(i + 2).id == 34) {
                Collections.swap(items, i, i + 2);
                break;
            }
        }

        skinRows.clear();
        skinNotice = null;
        final ArrayList<Object> sections = new ArrayList<>();
        ArrayList<Object> rows = new ArrayList<>();
        String title = "";
        items.add(UItem.asShadow(null));
        for (UItem item : items) {
            if (item.viewType == UniversalAdapter.VIEW_TYPE_SHADOW) {
                if (!rows.isEmpty()) {
                    final HashMap<String, Object> section = new HashMap<>();
                    section.put("id", ((Map<?, ?>) rows.get(0)).get("id"));
                    section.put("title", title);
                    section.put("rows", rows);
                    sections.add(section);
                }
                rows = new ArrayList<>();
                title = "";
            } else if (item.viewType == UniversalAdapter.VIEW_TYPE_HEADER) {
                title = String.valueOf(item.text);
            } else if (item.instanceOf(AccountCell.Factory.class)) {
                final TLGen_User user = org.telegram.messenger.AlkuGramLarp.apply(item.intValue, UserConfig.getInstance(item.intValue).getCurrentUser());
                final int unread = MessagesStorage.getInstance(item.intValue).getMainUnreadCount();
                rows.add(skinRow(String.valueOf(item.intValue), "account", UserObject.getUserName(user), unread > 0 ? LocaleController.formatNumber(unread, ',') : "", item));
            } else if (item.instanceOf(SuggestionCell.Factory.class)) {
                skinNotice = item;
                rows.add(skinRow("notice", "notice", item.text, "", null));
            } else if (item.instanceOf(SettingCell.Factory.class)) {
                final String id = item.object instanceof TLGen_AttachMenuBot_attachMenuBot ? "bot-" + ((TLGen_AttachMenuBot_attachMenuBot) item.object).bot_id : "row-" + item.id;
                rows.add(skinRow(id, item.accent ? "action" : "row", item.text, item.textValue, item));
            }
        }
        return sections;
    }

    private HashMap<String, Object> skinRow(String id, String kind, CharSequence title, CharSequence value, UItem item) {
        final int top = item == null ? 0 : (int) item.longValue, bottom = item == null ? 0 : (int) (item.longValue >> 32);
        final HashMap<String, Object> row = new HashMap<>();
        row.put("id", id);
        row.put("kind", kind);
        row.put("title", title == null ? "" : title.toString());
        // amounts: the fraction is smaller, as in tonAmountAttributedString
        final String text = value == null ? "" : value.toString().trim();
        final int point = item != null && (item.id == 12 || item.id == 13 || item.id == GRAM_WALLET_ITEM_ID) ? Math.max(text.lastIndexOf('.'), text.lastIndexOf(',')) : -1;
        row.put("value", point > 0 ? text.substring(0, point) : text);
        row.put("fraction", point > 0 ? text.substring(point) : "");
        row.put("badge", item != null && item.id == GRAM_WALLET_ITEM_ID ? alkuL("НОВОЕ", "NEW", "新", "جديد") : "");
        row.put("icon", id);
        row.put("top", String.format(Locale.US, "#%06X", top & 0xFFFFFF));
        row.put("bottom", String.format(Locale.US, "#%06X", bottom & 0xFFFFFF));
        row.put("plain", top == 0 && bottom == 0);
        if (item != null) {
            skinRows.put(id, item);
        }
        return row;
    }

    @Override
    public void skinOpen(String name) {
        switch (name) {
            case "edit":
                presentSettingFragment(new UserInfoActivity());
                return;
            case "qr": {
                final Bundle args = new Bundle();
                args.putLong("user_id", getUserConfig().getClientUserId());
                args.putBoolean(QrShareActivity.ARG_IMMEDIATE, true);
                presentFragment(new QrShareActivity(args));
                return;
            }
            case "search":
                alkuOpenSearch();
                return;
            case "photo":
                avatarTouchView.callOnClick();
                return;
            case "status":
                alkuShowEmojiStatus(skinAvatar != null ? skinAvatar : avatarTouchView);
                return;
            case "version":
                versionView.callOnClick();
                return;
        }
        final UItem item = skinRows.get(name);
        if (item == null) {
            return;
        }
        final View anchor = skinAvatar != null ? skinAvatar : avatarTouchView;
        if (item.instanceOf(SettingCell.Factory.class) && !(item.object instanceof TLGen_AttachMenuBot_attachMenuBot) && alkuOnClick(item, anchor)) {
            return;
        }
        onClick(item, anchor, 0, 0, 0);
    }

    @Override
    public View skinContent(String name) {
        final Context context = getContext();
        if (context == null) {
            return null;
        }
        if ("header".equals(name)) {
            AndroidUtilities.removeFromParent(topView);
            return topView;
        }
        if ("avatar".equals(name) || name.startsWith("account:")) {
            final int account;
            if ("avatar".equals(name)) {
                account = currentAccount;
            } else {
                final UItem item = skinRows.get(name.substring("account:".length()));
                if (item == null || !item.instanceOf(AccountCell.Factory.class)) {
                    return null;
                }
                account = item.intValue;
            }
            final TLGen_User user = org.telegram.messenger.AlkuGramLarp.apply(account, UserConfig.getInstance(account).getCurrentUser());
            final AvatarDrawable drawable = new AvatarDrawable();
            drawable.setInfo(account, user);
            final BackupImageView view = new BackupImageView(context);
            view.getImageReceiver().setCurrentAccount(account);
            view.setRoundRadius(dp(50));
            view.setForUserOrChat(user, drawable);
            if (account == currentAccount) {
                skinAvatar = view;
            }
            return view;
        }
        if ("status".equals(name)) {
            final Long id = UserObject.getEmojiStatusDocumentId(getUserConfig().getCurrentUser());
            if (id == null) {
                return null;
            }
            final BackupImageView view = new BackupImageView(context);
            final AnimatedEmojiDrawable emoji = new AnimatedEmojiDrawable(AnimatedEmojiDrawable.CACHE_TYPE_KEYBOARD, currentAccount, id);
            emoji.setColorFilter(new PorterDuffColorFilter(getThemedColor(Theme.key_profile_verifiedBackground), PorterDuff.Mode.SRC_IN));
            view.setAnimatedEmojiDrawable(emoji);
            return view;
        }
        if ("notice".equals(name) && skinNotice != null) {
            return skinNoticeCell = skinNoticeView(context);
        }
        return null;
    }

    private SuggestionCell skinNoticeView(Context context) {
        final SuggestionCell cell = new SuggestionCell(context, alkuBackdrop != null ? alkuBackdrop : getResourceProvider());
        cell.set(skinNotice.text, skinNotice.subtext, skinNotice.textValue, skinNotice.clickCallback, skinNotice.animatedText, skinNotice.clickCallback2);
        cell.updateColors();
        return cell;
    }

    @Override
    public double[] skinContentSize(String name) {
        if ("header".equals(name)) {
            return new double[]{(contentView.getWidth() > 0 ? contentView.getWidth() : AndroidUtilities.displaySize.x) / AndroidUtilities.density, alkuHeaderHeightDp()};
        }
        if (!"notice".equals(name) || skinNotice == null || getContext() == null) {
            return null;
        }
        final int width = Math.max(dp(200), (contentView.getWidth() > 0 ? contentView.getWidth() : AndroidUtilities.displaySize.x) - dp(32));
        final View cell = skinNoticeView(getContext());
        cell.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        return new double[]{width / AndroidUtilities.density, cell.getMeasuredHeight() / AndroidUtilities.density};
    }

    @Override
    public Drawable skinImage(String name) {
        final int id;
        switch (name) {
            case "qr":
                id = R.drawable.outline_header_qr_24;
                break;
            case "search":
                id = R.drawable.outline_header_search;
                break;
            case "chevron":
                id = R.drawable.alkugram_ios_chevron;
                break;
            default: {
                final UItem item = skinRows.get(name);
                id = item == null ? 0 : item.iconResId;
            }
        }
        return id == 0 || getContext() == null ? null : getContext().getResources().getDrawable(id);
    }

    @Override
    public String skinVersion() {
        return getVersionName();
    }

    @Override
    public void skinScrolled(int dy) {
        glassEngine.onScrolled(0, dy);
        contentView.invalidate();
        updateActionBarVisible();
    }

    @Override
    public void skinFailed(String error) {
        if (skinPage == null) {
            return;
        }
        FileLog.e("alkugram skin: the settings page of " + skinPage.skin.id + " failed: " + error);
        skinFailedId = skinPage.skin.id;
        AndroidUtilities.runOnUIThread(this::updateSkin);
    }

    // endregion

    private interface ChoiceHandler {
        void onChoice(int index);
    }

    private void showChoice(String title, CharSequence[] choices, ChoiceHandler handler) {
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
        builder.setTitle(title);
        builder.setItems(choices, (dialog, index) -> {
            handler.onChoice(index);
            listView.adapter.update(true);
        });
        showDialog(builder.create());
    }
}
