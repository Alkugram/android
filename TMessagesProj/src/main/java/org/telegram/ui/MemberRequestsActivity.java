package org.telegram.ui;

import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Delegates.MemberRequestsDelegate;

public class MemberRequestsActivity extends BaseFragment {

    public static final int searchMenuItem = 0;
    // AlkuGram: answer every pending request at once.
    private static final int alkuApproveAll = 100;
    private static final int alkuDeclineAll = 101;

    private final MemberRequestsDelegate delegate;
    private final long alkuChatId;

    public MemberRequestsActivity(long chatId) {
        alkuChatId = chatId;
        delegate = new MemberRequestsDelegate(this, getLayoutContainer(), chatId, true) {
            @Override
            protected void onImportersChanged(String query, boolean fromCache, boolean fromHide) {
                if (fromHide) {
                    actionBar.setSearchFieldText("");
                } else {
                    super.onImportersChanged(query, fromCache, fromHide);
                }
            }
        };
    }

    @Override
    public View createView(Context context) {
        actionBar.setAllowOverlayTitle(true);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == alkuApproveAll || id == alkuDeclineAll) {
                    alkuAnswerAll(id == alkuApproveAll);
                }
            }
        });
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(delegate.isChannel ? LocaleController.getString(R.string.SubscribeRequests) : LocaleController.getString(R.string.MemberRequests));

        ActionBarMenu menu = actionBar.createMenu();
        ActionBarMenuItem searchItem = menu.addItem(searchMenuItem, R.drawable.outline_header_search)
                .setIsSearchField(true)
                .setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                    @Override
                    public void onSearchExpand() {
                        super.onSearchExpand();
                        delegate.setSearchExpanded(true);
                    }
                    @Override
                    public void onSearchCollapse() {
                        super.onSearchCollapse();
                        delegate.setSearchExpanded(false);
                        delegate.setQuery(null);
                    }
                    @Override
                    public void onTextChanged(EditText editText) {
                        super.onTextChanged(editText);
                        delegate.setQuery(editText.getText().toString());
                    }
                });
        searchItem.setSearchFieldHint(LocaleController.getString(R.string.Search));
        searchItem.setVisibility(View.GONE);
        ActionBarMenuItem alkuOther = menu.addItem(10, R.drawable.ic_ab_other);
        alkuOther.addSubItem(alkuApproveAll, R.drawable.msg_select, org.telegram.messenger.AlkuGramLang.alkuL("Принять все заявки", "Approve All Requests", "批准所有申请", "قبول كل الطلبات"));
        alkuOther.addSubItem(alkuDeclineAll, R.drawable.msg_delete, org.telegram.messenger.AlkuGramLang.alkuL("Отклонить все заявки", "Decline All Requests", "拒绝所有申请", "رفض جميع الطلبات"))
            .setColors(org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_text_RedRegular), org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_text_RedRegular));

        FrameLayout rootLayout = delegate.getRootLayout();
        actionBar.setAdaptiveBackground(delegate.getRecyclerView(), false);
        delegate.loadMembers();

        return fragmentView = rootLayout;
    }

    /** AlkuGram: approves or declines all pending join requests in one server call (messages.hideAllChatJoinRequests). */
    private void alkuAnswerAll(boolean approve) {
        if (getParentActivity() == null) {
            return;
        }
        final org.telegram.tgnet.TLRPC.ChatFull full = getMessagesController().getChatFull(alkuChatId);
        final int count = full != null ? full.requests_pending : 0;
        final String countText = count > 0 ? " (" + count + ")" : "";
        org.telegram.ui.ActionBar.AlertDialog.Builder builder = new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setTitle(approve ? org.telegram.messenger.AlkuGramLang.alkuL("Принять все заявки?", "Approve all requests?", "接受所有申请？", "الموافقة على جميع الطلبات؟") : org.telegram.messenger.AlkuGramLang.alkuL("Отклонить все заявки?", "Decline all requests?", "拒绝所有申请？", "رفض جميع الطلبات؟"));
        builder.setMessage(approve
            ? org.telegram.messenger.AlkuGramLang.alkuL("Все, кто подал заявку, станут участниками.", "Everyone who requested to join will become a member.", "所有申请加入的人将成为成员。", "كل من طلب الانضمام سيصبح عضوًا.")
            : org.telegram.messenger.AlkuGramLang.alkuL("Все заявки на вступление будут отклонены.", "All join requests will be declined.", "所有加入申请将被拒绝。", "سيتم رفض جميع طلبات الانضمام."));
        builder.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        builder.setPositiveButton(approve ? org.telegram.messenger.AlkuGramLang.alkuL("Принять", "Approve", "批准", "موافقة") : org.telegram.messenger.AlkuGramLang.alkuL("Отклонить", "Decline", "拒绝", "رفض"), (d, w) -> {
            final int account = currentAccount;
            final long chatId = alkuChatId;
            // The progress toast lives on its own, so leaving this screen doesn't interrupt it.
            org.telegram.messenger.AlkuGramBulkTask.runSingle(
                approve ? org.telegram.messenger.AlkuGramLang.alkuL("Принимаем заявки", "Approving requests", "正在批准申请", "جارٍ الموافقة على الطلبات") : org.telegram.messenger.AlkuGramLang.alkuL("Отклоняем заявки", "Declining requests", "正在拒绝申请", "جارٍ رفض الطلبات"),
                org.telegram.messenger.AlkuGramLang.alkuL("Заявок", "Requests", "申请", "الطلبات") + countText,
                (index, done) -> {
                    org.telegram.tgnet.TLRPC.TL_messages_hideAllChatJoinRequests req = new org.telegram.tgnet.TLRPC.TL_messages_hideAllChatJoinRequests();
                    req.approved = approve;
                    req.peer = org.telegram.messenger.MessagesController.getInstance(account).getInputPeer(-chatId);
                    org.telegram.tgnet.ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
                        if (response instanceof org.telegram.tgnet.TLRPC.Updates) {
                            org.telegram.messenger.MessagesController.getInstance(account).processUpdates((org.telegram.tgnet.TLRPC.Updates) response, false);
                        }
                        org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                            org.telegram.messenger.MessagesController.getInstance(account).loadFullChat(chatId, 0, true);
                            if (!isFinishing() && fragmentView != null) {
                                finishFragment();
                            }
                            done.run();
                        });
                    });
                },
                approve ? org.telegram.messenger.AlkuGramLang.alkuL("Принято заявок", "Requests approved", "已批准的申请", "طلبات مقبولة") + countText : org.telegram.messenger.AlkuGramLang.alkuL("Отклонено заявок", "Requests declined", "已拒绝的申请", "طلبات مرفوضة") + countText);
        });
        showDialog(builder.create());
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        return delegate.onBackPressed(invoked);
    }
}
