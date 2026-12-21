package com.mario.myuienhance.notes;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.webkit.WebView;

import java.io.File;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * myui系统增强 - Moto 笔记增强 Hook（作用域：com.motorola.stylus）
 * 作者: Mario
 *
 * 1. 空白笔记全选不复制空白（去除 207 行空段落填充 + 旧笔记空行清理 + 智能全选裁剪 + 剪贴板尾部空行清理）
 * 2. 优化移除「绘图」选项（底部导航栏绘图标签 + ViewPager2 绘图页 + 悬浮新建绘图 + 编辑页绘图模式按钮）
 * 3. 待办事项实时双向同步桥（向 2×2 桌面小组件推送 .mntc 清单，支持直接勾选回写与点击直达）
 */
public final class MotoNotesHook implements IXposedHookLoadPackage {
    private static final String TAG = "MYUI-Notes";
    private static final String TARGET_PKG = NotesConfig.TARGET_PKG;

    private static final int ID_NAV_DRAWINGS = 0x7f09030f;
    private static final int STR_TIP_DRAW_MODE = 0x7f1205dd;
    private static final int STR_TIP_CREATE_DRAW = 0x7f1205e6;

    private static volatile NotesConfig sConfig = new NotesConfig();
    private static volatile Application sApp;
    private static volatile String sProcName = "";
    private static volatile int sResTipDrawMode = STR_TIP_DRAW_MODE;
    private static volatile int sResTipCreateDraw = STR_TIP_CREATE_DRAW;
    private static volatile Handler sMainHandler;

    private static final Runnable sPushTodosRunnable = new Runnable() {
        @Override
        public void run() {
            pushTodosSnapshotAsync();
        }
    };

    private static final String JS_CLEAN_EDITOR_PATCH =
            "(function(){"
            + "if(window.__motoNotesCleanPatchInstalled){return;}"
            + "window.__motoNotesCleanPatchInstalled=true;"
            + "try{"
            + "  var st=document.createElement('style');"
            + "  st.textContent='#editor, #editor .ql-editor{min-height:72vh !important;}';"
            + "  (document.head||document.documentElement).appendChild(st);"
            + "}catch(e){}"
            + "function isEmptyText(t){return !t||t.replace(/[\\s\\u00A0\\u200B\\uFEFF]/g,'').length===0;}"
            + "function trimTrailingBlankLines(t){"
            + "  if(!t)return '';"
            + "  if(isEmptyText(t))return '';"
            + "  return t.replace(/(?:\\r?\\n[ \\t\\u00A0\\u200B\\uFEFF]*)+$/g,'');"
            + "}"
            + "function trimTrailingEmptyHtml(h){"
            + "  if(!h)return '';"
            + "  return h.replace(/(?:<p[^>]*>(?:<br\\s*\\/?>|[ \\t\\u00A0\\u200B\\uFEFF])*<\\/p>)+$/gi,'');"
            + "}"
            + "function isBlockBlank(el){"
            + "  if(!el)return true;"
            + "  if(el.querySelector&&el.querySelector('img,table,audio-player-element,audio-recorder,hr,video,iframe'))return false;"
            + "  return isEmptyText(el.textContent);"
            + "}"
            + "function trimSelectionToRealContent(){"
            + "  try{"
            + "    if(!window.__motoNotesCleanEnabled)return;"
            + "    var sel=window.getSelection();"
            + "    if(!sel||sel.rangeCount===0||sel.isCollapsed)return;"
            + "    var root=document.querySelector('.ql-editor')||document.getElementById('editor');"
            + "    if(!root)return;"
            + "    var range=sel.getRangeAt(0);"
            + "    var blocks=root.children;"
            + "    var lastIdx=-1;"
            + "    for(var i=blocks.length-1;i>=0;i--){"
            + "      if(!isBlockBlank(blocks[i])){lastIdx=i;break;}"
            + "    }"
            + "    if(lastIdx<0){"
            + "      sel.collapse(root,0);"
            + "      return;"
            + "    }"
            + "    var raw=sel.toString();"
            + "    var trimmed=trimTrailingBlankLines(raw);"
            + "    if(trimmed.length===raw.length)return;"
            + "    var lastBlock=blocks[lastIdx];"
            + "    if(range.comparePoint&&range.comparePoint(lastBlock,lastBlock.childNodes.length)<=0){"
            + "      var nr=document.createRange();"
            + "      nr.setStart(range.startContainer,range.startOffset);"
            + "      nr.setEnd(lastBlock,lastBlock.childNodes.length);"
            + "      sel.removeAllRanges();"
            + "      sel.addRange(nr);"
            + "    }"
            + "  }catch(e){}"
            + "}"
            + "var _trimTimer=null;"
            + "document.addEventListener('selectionchange',function(){"
            + "  if(!window.__motoNotesCleanEnabled)return;"
            + "  if(_trimTimer)clearTimeout(_trimTimer);"
            + "  _trimTimer=setTimeout(trimSelectionToRealContent,40);"
            + "},true);"
            + "document.addEventListener('copy',function(e){"
            + "  try{"
            + "    if(!window.__motoNotesCleanEnabled)return;"
            + "    var sel=window.getSelection();"
            + "    if(!sel||sel.isCollapsed)return;"
            + "    var raw=sel.toString();"
            + "    var clean=trimTrailingBlankLines(raw);"
            + "    if(clean!==raw){"
            + "      e.preventDefault();"
            + "      e.stopImmediatePropagation();"
            + "      if(e.clipboardData){"
            + "        e.clipboardData.setData('text/plain',clean);"
            + "        var html='';"
            + "        if(window.quill){"
            + "          var r=window.quill.getSelection();"
            + "          if(r&&r.length>0&&window.quill.getSemanticHTML){"
            + "            html=trimTrailingEmptyHtml(window.quill.getSemanticHTML(r.index,r.length));"
            + "          }"
            + "        }"
            + "        if(html)e.clipboardData.setData('text/html',html);"
            + "      }"
            + "    }"
            + "  }catch(err){}"
            + "},true);"
            + "document.addEventListener('click',function(e){"
            + "  try{"
            + "    if(window.quill&&e.target===document.body){window.quill.focus();}"
            + "  }catch(err){}"
            + "});"
            + "function wrapQuillCopy(){"
            + "  try{"
            + "    if(!window.quill||!window.quill.clipboard||window.quill.clipboard.__motoWrapped)return;"
            + "    var orig=window.quill.clipboard.onCopy;"
            + "    if(typeof orig==='function'){"
            + "      window.quill.clipboard.__motoWrapped=true;"
            + "      window.quill.clipboard.onCopy=function(range,isCut){"
            + "        var res=orig.call(this,range,isCut);"
            + "        if(window.__motoNotesCleanEnabled&&res){"
            + "          if(typeof res.text==='string')res.text=trimTrailingBlankLines(res.text);"
            + "          if(typeof res.html==='string')res.html=trimTrailingEmptyHtml(res.html);"
            + "        }"
            + "        return res;"
            + "      };"
            + "    }"
            + "  }catch(e){}"
            + "}"
            + "wrapQuillCopy();"
            + "setTimeout(wrapQuillCopy,400);"
            + "setTimeout(wrapQuillCopy,1200);"
            + "})();";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (lpparam == null || !TARGET_PKG.equals(lpparam.packageName)) return;

        sProcName = lpparam.processName != null ? lpparam.processName : "";
        Log.i(TAG, "Loaded into " + sProcName);
        XposedBridge.log(TAG + ": hooking " + sProcName);

        hookApplication(lpparam.classLoader);
        if (sProcName.endsWith(":UI") || TARGET_PKG.equals(sProcName)) {
            hookBlankNoteSelectCopy(lpparam.classLoader);
            hookHideDrawingUi(lpparam.classLoader);
            hookTodoSyncEvents(lpparam.classLoader);
        }
    }

    private void hookApplication(ClassLoader cl) {
        try {
            XposedHelpers.findAndHookMethod(
                    "com.motorola.stylus.StylusApp",
                    cl,
                    "onCreate",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            try {
                                Application app = (Application) param.thisObject;
                                initInApp(app);
                            } catch (Throwable t) {
                                Log.e(TAG, "StylusApp.onCreate init failed", t);
                            }
                        }
                    }
            );
        } catch (Throwable t) {
            Log.w(TAG, "StylusApp hook fallback to Application", t);
            try {
                XposedHelpers.findAndHookMethod(Application.class, "onCreate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (sApp == null && param.thisObject instanceof Application) {
                            initInApp((Application) param.thisObject);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static void initInApp(final Application app) {
        if (sApp != null) return;
        sApp = app;
        sMainHandler = new Handler(Looper.getMainLooper());
        sConfig = NotesConfig.load(app);
        final boolean isUiProc = sProcName.endsWith(":UI");

        try {
            int dm = app.getResources().getIdentifier("tip_bottom_item_draw_mode", "string", TARGET_PKG);
            if (dm != 0) sResTipDrawMode = dm;
            int cd = app.getResources().getIdentifier("tip_create_draw_note", "string", TARGET_PKG);
            if (cd != 0) sResTipCreateDraw = cd;
        } catch (Throwable ignored) {}

        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || intent.getAction() == null) return;
                String act = intent.getAction();
                if (NotesConfig.ACTION_CONFIG.equals(act)) {
                    sConfig = NotesConfig.fromIntent(intent, sConfig);
                    sConfig.save(app);
                    if (isUiProc) {
                        Log.i(TAG, "Config updated: blankFix=" + sConfig.fixBlankSelectCopy
                                + " hideDrawTab=" + sConfig.hideDrawTab
                                + " hideDrawTool=" + sConfig.hideDrawTool);
                        sendPong(app);
                    }
                } else if (NotesConfig.ACTION_PING.equals(act)) {
                    if (isUiProc) {
                        sendPong(app);
                        scheduleTodosPush(80L);
                    } else {
                        sMainHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                sendPong(app);
                            }
                        }, 180L);
                        scheduleTodosPush(240L);
                    }
                } else if (NotesConfig.ACTION_REQUEST_TODOS.equals(act)) {
                    scheduleTodosPush(isUiProc ? 50L : 220L);
                } else if (NotesConfig.ACTION_TOGGLE_TODO.equals(act)) {
                    final String fileName = intent.getStringExtra("fileName");
                    final long todoId = intent.getLongExtra("todoId", -1L);
                    final boolean checked = intent.getBooleanExtra("checked", false);
                    if (isUiProc) {
                        handleRemoteToggleTodo(app, fileName, todoId, checked);
                    } else {
                        sMainHandler.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                handleRemoteToggleTodo(app, fileName, todoId, checked);
                            }
                        }, 220L);
                    }
                }
            }
        };

        IntentFilter f = new IntentFilter();
        f.addAction(NotesConfig.ACTION_PING);
        f.addAction(NotesConfig.ACTION_CONFIG);
        f.addAction(NotesConfig.ACTION_REQUEST_TODOS);
        f.addAction(NotesConfig.ACTION_TOGGLE_TODO);
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(receiver, f, Context.RECEIVER_EXPORTED);
        } else {
            app.registerReceiver(receiver, f);
        }

        if (isUiProc) {
            scheduleTodosPush(600L);
        }
        Log.i(TAG, "MotoNotesHook ready inside " + sProcName);
    }

    private static void sendPong(Context ctx) {
        try {
            Intent pong = new Intent(NotesConfig.ACTION_PONG);
            pong.setPackage(NotesConfig.MODULE_PKG);
            pong.putExtra("fixBlankSelectCopy", sConfig.fixBlankSelectCopy);
            pong.putExtra("hideDrawTab", sConfig.hideDrawTab);
            pong.putExtra("hideDrawTool", sConfig.hideDrawTool);
            ctx.sendBroadcast(pong);
        } catch (Throwable ignored) {}
    }

    private static void scheduleTodosPush(long delayMs) {
        Handler h = sMainHandler;
        if (h == null) return;
        h.removeCallbacks(sPushTodosRunnable);
        h.postDelayed(sPushTodosRunnable, delayMs);
    }

    private static void pushTodosSnapshotAsync() {
        final Application app = sApp;
        if (app == null) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File notesDir = app.getExternalFilesDir("Notes");
                    String json = MntcCodec.scanToSnapshotJson(notesDir);
                    Intent i = new Intent(NotesConfig.ACTION_TODOS_SNAPSHOT);
                    i.setPackage(NotesConfig.MODULE_PKG);
                    i.putExtra("snapshot_json", json);
                    app.sendBroadcast(i);
                    Log.i(TAG, "Pushed todo snapshot (" + json.length() + " chars)");
                } catch (Throwable t) {
                    Log.w(TAG, "pushTodosSnapshotAsync failed", t);
                }
            }
        }, "MYUI-Notes-TodoSync").start();
    }

    private static void handleRemoteToggleTodo(final Application app, final String fileName, final long todoId, final boolean checked) {
        if (TextUtils.isEmpty(fileName) || todoId < 0L) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File notesDir = app.getExternalFilesDir("Notes");
                    if (notesDir == null) return;
                    File target = new File(notesDir, fileName);
                    boolean ok = MntcCodec.toggleTodoInMntc(target, todoId, checked);
                    Log.i(TAG, "Remote toggle todo file=" + fileName + " id=" + todoId + " checked=" + checked + " ok=" + ok);
                    if (ok) {
                        try {
                            Intent reload = new Intent("com.motorola.stylus.ACTION_RELOAD");
                            reload.setPackage(TARGET_PKG);
                            app.sendBroadcast(reload, "com.motorola.stylus.ONLY_MOTO_NOTE");
                        } catch (Throwable ignored) {}
                        pushTodosSnapshotAsync();
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "handleRemoteToggleTodo failed", t);
                }
            }
        }, "MYUI-Notes-TodoToggle").start();
    }

    // ==================== FEATURE 1: 空白笔记全选不复制空白 ====================
    private void hookBlankNoteSelectCopy(ClassLoader cl) {
        patchStaticEmptyTemplate(cl, "i4.b0", "C0");
        patchStaticEmptyTemplate(cl, "com.motorola.stylus.note.text.TextNoteActivity", "x1");

        try {
            final Class<?> webLayerClass = XposedHelpers.findClass("i4.b0", cl);
            XposedBridge.hookAllMethods(webLayerClass, "o", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    applyBlankTemplateField(webLayerClass, "C0");
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Hook i4.b0.o skipped: " + t.getMessage());
        }

        try {
            final Class<?> textActClass = XposedHelpers.findClass("com.motorola.stylus.note.text.TextNoteActivity", cl);
            XposedBridge.hookAllMethods(textActClass, "h1", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    applyBlankTemplateField(textActClass, "x1");
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Hook TextNoteActivity.h1 skipped: " + t.getMessage());
        }

        try {
            Class<?> composerClass = XposedHelpers.findClass("com.motorola.stylus.note.text.composer.EditTextComposer", cl);
            XC_MethodHook htmlHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.fixBlankSelectCopy) return;
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof String) {
                        String raw = (String) param.args[0];
                        String cleaned = stripExcessiveTrailingBlankParagraphs(raw);
                        if (!cleaned.equals(raw)) {
                            param.args[0] = cleaned;
                            Log.i(TAG, "Trimmed loaded note HTML blank filler (" + raw.length() + " -> " + cleaned.length() + ")");
                        }
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof WebView) {
                        injectEditorJs((WebView) param.thisObject);
                    }
                }
            };
            XC_MethodHook attachHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof WebView) {
                        injectEditorJs((WebView) param.thisObject);
                    }
                }
            };
            XposedBridge.hookAllMethods(composerClass, "Q", htmlHook);
            XposedBridge.hookAllMethods(composerClass, "setHtml", htmlHook);
            XposedBridge.hookAllMethods(composerClass, "onAttachedToWindow", attachHook);
            try {
                Class<?> webClientClass = XposedHelpers.findClass("i4.e", cl);
                XposedBridge.hookAllMethods(webClientClass, "onPageFinished", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (param.args != null && param.args.length > 0 && param.args[0] instanceof WebView) {
                            injectEditorJs((WebView) param.args[0]);
                        }
                    }
                });
            } catch (Throwable ignored) {}
            Log.i(TAG, "Hooked EditTextComposer for smart select-all & clean copy");
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook EditTextComposer", t);
        }

        try {
            XposedHelpers.findAndHookMethod(
                    ClipboardManager.class,
                    "setPrimaryClip",
                    ClipData.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) {
                            if (!sConfig.fixBlankSelectCopy) return;
                            try {
                                ClipData clip = (ClipData) param.args[0];
                                if (clip == null || clip.getItemCount() == 0) return;
                                ClipData.Item item = clip.getItemAt(0);
                                if (item == null || item.getUri() != null || item.getIntent() != null) return;
                                CharSequence rawText = item.getText();
                                if (rawText == null) return;
                                String rawStr = rawText.toString();
                                String cleaned = trimTrailingBlankLines(rawStr);
                                String rawHtml = item.getHtmlText();
                                String cleanedHtml = rawHtml != null ? trimTrailingEmptyHtml(rawHtml) : null;

                                if (cleaned.isEmpty() && isWhitespaceOnly(rawStr)) {
                                    param.setResult(null);
                                    return;
                                }
                                if (!cleaned.equals(rawStr) || (rawHtml != null && !cleanedHtml.equals(rawHtml))) {
                                    CharSequence label = clip.getDescription() != null ? clip.getDescription().getLabel() : "note";
                                    ClipData next = (cleanedHtml != null && !cleanedHtml.isEmpty())
                                            ? ClipData.newHtmlText(label, cleaned, cleanedHtml)
                                            : ClipData.newPlainText(label, cleaned);
                                    param.args[0] = next;
                                    Log.i(TAG, "Cleaned clipboard trailing blank lines (" + rawStr.length() + " -> " + cleaned.length() + ")");
                                }
                            } catch (Throwable t) {
                                Log.w(TAG, "Clipboard clean error", t);
                            }
                        }
                    }
            );
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook ClipboardManager.setPrimaryClip", t);
        }
    }

    private static void patchStaticEmptyTemplate(ClassLoader cl, String className, String fieldName) {
        try {
            Class<?> cls = XposedHelpers.findClass(className, cl);
            applyBlankTemplateField(cls, fieldName);
        } catch (Throwable t) {
            Log.w(TAG, "Static field patch skipped for " + className + "." + fieldName + ": " + t.getMessage());
        }
    }

    private static void applyBlankTemplateField(Class<?> cls, String fieldName) {
        try {
            if (!sConfig.fixBlankSelectCopy) return;
            Field f = cls.getDeclaredField(fieldName);
            f.setAccessible(true);
            Object cur = f.get(null);
            if (cur instanceof String && ((String) cur).length() > 22) {
                f.set(null, "<p><br></p>");
                Log.i(TAG, "Trimmed blank template " + cls.getSimpleName() + "." + fieldName + " from " + ((String) cur).length() + " chars to <p><br></p>");
            }
        } catch (Throwable ignored) {}
    }

    private static void injectEditorJs(final WebView wv) {
        if (wv == null) return;
        final String js = "window.__motoNotesCleanEnabled=" + (sConfig.fixBlankSelectCopy ? "true" : "false") + ";" + JS_CLEAN_EDITOR_PATCH;
        wv.post(new Runnable() {
            @Override
            public void run() {
                try { wv.evaluateJavascript(js, null); } catch (Throwable ignored) {}
            }
        });
        wv.postDelayed(new Runnable() {
            @Override
            public void run() {
                try { wv.evaluateJavascript(js, null); } catch (Throwable ignored) {}
            }
        }, 450L);
    }

    private static boolean isWhitespaceOnly(String s) {
        if (s == null || s.isEmpty()) return true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isWhitespace(c) && c != '\u00A0' && c != '\u200B' && c != '\uFEFF') {
                return false;
            }
        }
        return true;
    }

    private static String trimTrailingBlankLines(String s) {
        if (s == null || s.isEmpty()) return "";
        if (isWhitespaceOnly(s)) return "";
        int end = s.length();
        while (end > 0) {
            int lineStart = end;
            while (lineStart > 0 && s.charAt(lineStart - 1) != '\n' && s.charAt(lineStart - 1) != '\r') {
                lineStart--;
            }
            if (isWhitespaceOnly(s.substring(lineStart, end))) {
                int cut = lineStart;
                if (cut > 0 && s.charAt(cut - 1) == '\n') cut--;
                if (cut > 0 && s.charAt(cut - 1) == '\r') cut--;
                if (cut == end) break;
                end = cut;
            } else {
                break;
            }
        }
        return s.substring(0, end);
    }

    private static String trimTrailingEmptyHtml(String html) {
        if (html == null || html.isEmpty()) return "";
        return html.replaceAll("(?i)(?:<p[^>]*>(?:<br\\s*/?>|[ \\t\\u00A0\\u200B\\uFEFF])*</p>)+$", "");
    }

    private static String stripExcessiveTrailingBlankParagraphs(String html) {
        if (html == null || html.length() < 55) return html;
        String stripped = html.replaceFirst("(?i)(?:<p[^>]*>(?:<br\\s*/?>|[ \\t\\u00A0\\u200B\\uFEFF])*</p>){5,}$", "");
        if (stripped.length() == html.length()) return html;
        return stripped.isEmpty() ? "<p><br></p>" : stripped;
    }

    // ==================== FEATURE 2: 优化移除「绘图」选项 ====================
    private void hookHideDrawingUi(ClassLoader cl) {
        try {
            Class<?> mgrClass = XposedHelpers.findClass("com.motorola.stylus.manager.NoteManagerActivity", cl);
            XposedHelpers.findAndHookMethod(mgrClass, "onCreate", android.os.Bundle.class, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (sConfig.hideDrawTab) {
                            Object act = param.thisObject;
                            Object h0Obj = XposedHelpers.getObjectField(act, "h0");
                            boolean removedFrag = false;
                            if (h0Obj instanceof List) {
                                List<?> frags = (List<?>) h0Obj;
                                Iterator<?> it = frags.iterator();
                                while (it.hasNext()) {
                                    Object f = it.next();
                                    if (f != null && f.getClass().getName().contains("CanvasesFragment")) {
                                        it.remove();
                                        removedFrag = true;
                                    }
                                }
                            }

                            Object vp2 = XposedHelpers.getObjectField(act, "Z");
                            if (removedFrag && vp2 != null) {
                                try {
                                    Object adapter = XposedHelpers.callMethod(vp2, "getAdapter");
                                    if (adapter != null) {
                                        XposedHelpers.callMethod(vp2, "setAdapter", adapter);
                                    }
                                } catch (Throwable t2) {
                                    Log.w(TAG, "ViewPager2 adapter refresh warning", t2);
                                }
                            }

                            Object nav = XposedHelpers.getObjectField(act, "g0");
                            if (nav != null) {
                                Menu menu = (Menu) XposedHelpers.callMethod(nav, "getMenu");
                                if (menu != null) {
                                    menu.removeItem(ID_NAV_DRAWINGS);
                                    for (int idx = menu.size() - 1; idx >= 0; idx--) {
                                        MenuItem mi = menu.getItem(idx);
                                        if (mi != null && mi.getTitle() != null) {
                                            String title = mi.getTitle().toString();
                                            if (title.contains("绘图") || title.contains("画布") || title.equalsIgnoreCase("Drawings") || title.equalsIgnoreCase("Canvases")) {
                                                menu.removeItem(mi.getItemId());
                                            }
                                        }
                                    }
                                }
                            }
                            Log.i(TAG, "Removed Drawing tab & CanvasesFragment from NoteManagerActivity");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "NoteManagerActivity hide draw tab error", t);
                    } finally {
                        if (param.thisObject instanceof Activity) {
                            handleWidgetRouteIntent((Activity) param.thisObject, ((Activity) param.thisObject).getIntent());
                        }
                    }
                }
            });
            XposedBridge.hookAllMethods(mgrClass, "onNewIntent", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.thisObject instanceof Activity && param.args != null && param.args.length > 0 && param.args[0] instanceof Intent) {
                        handleWidgetRouteIntent((Activity) param.thisObject, (Intent) param.args[0]);
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook NoteManagerActivity.onCreate", t);
        }

        try {
            Class<?> vp2Cls = XposedHelpers.findClass("androidx.viewpager2.widget.ViewPager2", cl);
            XC_MethodHook vpRemap = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.hideDrawTab) return;
                    if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof Integer)) return;
                    int requested = (Integer) param.args[0];
                    if (requested < 2) return;
                    try {
                        Object adapter = XposedHelpers.callMethod(param.thisObject, "getAdapter");
                        if (adapter == null) return;
                        Object listObj = null;
                        try { listObj = XposedHelpers.getObjectField(adapter, "m"); } catch (Throwable ignored) {}
                        if (listObj instanceof List && ((List<?>) listObj).size() == 2) {
                            param.args[0] = 1;
                        }
                    } catch (Throwable ignored) {}
                }
            };
            XposedBridge.hookAllMethods(vp2Cls, "setCurrentItem", vpRemap);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook ViewPager2.setCurrentItem", t);
        }

        try {
            Class<?> fabCls = XposedHelpers.findClass("com.motorola.stylus.note.checklist.widget.FabMenuLayout", cl);
            XposedBridge.hookAllMethods(fabCls, "setMenu", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.hideDrawTab) return;
                    if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof List)) return;
                    try {
                        List<?> orig = (List<?>) param.args[0];
                        List<Object> filtered = new ArrayList<>();
                        for (Object item : orig) {
                            if (!isDrawFabItem(item)) filtered.add(item);
                        }
                        if (filtered.size() != orig.size()) {
                            param.args[0] = filtered;
                            Log.i(TAG, "Filtered DrawNote from FabMenuLayout (" + orig.size() + " -> " + filtered.size() + ")");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "FabMenuLayout filter error", t);
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook FabMenuLayout.setMenu", t);
        }

        try {
            Class<?> barCls = XposedHelpers.findClass("com.motorola.stylus.note.menu.BottomToolBar", cl);
            XposedBridge.hookAllMethods(barCls, "setup", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!sConfig.hideDrawTool) return;
                    if (param.args == null || param.args.length == 0 || !(param.args[0] instanceof List)) return;
                    try {
                        List<?> orig = (List<?>) param.args[0];
                        List<Object> filtered = new ArrayList<>();
                        for (Object item : orig) {
                            if (!isDrawToolbarItem(item)) filtered.add(item);
                        }
                        if (filtered.size() != orig.size()) {
                            param.args[0] = filtered;
                            Log.i(TAG, "Filtered Draw Mode tool from BottomToolBar (" + orig.size() + " -> " + filtered.size() + ")");
                        }
                    } catch (Throwable t) {
                        Log.w(TAG, "BottomToolBar filter error", t);
                    }
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "Failed to hook BottomToolBar.setup", t);
        }
    }

    private static boolean isDrawFabItem(Object item) {
        if (item == null) return false;
        try {
            for (Field f : item.getClass().getDeclaredFields()) {
                f.setAccessible(true);
                Object v = f.get(item);
                if (v instanceof String && "DrawNote".equalsIgnoreCase((String) v)) return true;
                if (v instanceof Integer) {
                    int iv = (Integer) v;
                    if (iv == sResTipCreateDraw || iv == STR_TIP_CREATE_DRAW) return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static boolean isDrawToolbarItem(Object item) {
        if (item == null) return false;
        try {
            Class<?> c = item.getClass();
            while (c != null && c != Object.class) {
                for (Field f : c.getDeclaredFields()) {
                    f.setAccessible(true);
                    Object v = f.get(item);
                    if (v instanceof Integer) {
                        int iv = (Integer) v;
                        if (iv == sResTipDrawMode || iv == STR_TIP_DRAW_MODE) return true;
                    }
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}
        return false;
    }

    // ==================== FEATURE 3: 待办事项实时同步钩子 ====================
    private void hookTodoSyncEvents(ClassLoader cl) {
        try {
            Class<?> repoCls = XposedHelpers.findClass("com.motorola.stylus.note.o0", cl);
            XC_MethodHook syncHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    scheduleTodosPush(400L);
                }
            };
            XposedBridge.hookAllMethods(repoCls, "h0", syncHook);
            XposedBridge.hookAllMethods(repoCls, "g0", syncHook);
            Log.i(TAG, "Hooked NoteRepositoryImpl (o0) for live todo widget sync");
        } catch (Throwable t) {
            Log.w(TAG, "NoteRepositoryImpl hook skipped: " + t.getMessage());
        }

        try {
            Class<?> chkAct = XposedHelpers.findClass("com.motorola.stylus.note.checklist.ChecklistNoteActivity", cl);
            XC_MethodHook chkSyncHook = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    scheduleTodosPush(450L);
                }
            };
            XposedBridge.hookAllMethods(chkAct, "V", chkSyncHook);
            XposedBridge.hookAllMethods(chkAct, "onBackPressed", chkSyncHook);
            XposedBridge.hookAllMethods(chkAct, "onDestroy", chkSyncHook);
            Log.i(TAG, "Hooked ChecklistNoteActivity for live todo widget sync");
        } catch (Throwable t) {
            Log.w(TAG, "ChecklistNoteActivity hook skipped: " + t.getMessage());
        }
    }

    private static void handleWidgetRouteIntent(final Activity act, Intent intent) {
        if (act == null || intent == null) return;
        final String openFile = intent.getStringExtra("moto_enhance_open_checklist_file");
        final boolean newChecklist = intent.getBooleanExtra("moto_enhance_new_checklist", false);
        final boolean switchTodoTab = intent.getBooleanExtra("moto_enhance_switch_todo_tab", false);
        if (TextUtils.isEmpty(openFile) && !newChecklist && !switchTodoTab) return;

        intent.removeExtra("moto_enhance_open_checklist_file");
        intent.removeExtra("moto_enhance_new_checklist");
        intent.removeExtra("moto_enhance_switch_todo_tab");

        Handler h = sMainHandler != null ? sMainHandler : new Handler(Looper.getMainLooper());
        h.post(new Runnable() {
            @Override
            public void run() {
                try {
                    Object vp2 = XposedHelpers.getObjectField(act, "Z");
                    if (vp2 != null) {
                        XposedHelpers.callMethod(vp2, "setCurrentItem", 2, false);
                    }
                } catch (Throwable ignored) {}

                try {
                    if (!TextUtils.isEmpty(openFile)) {
                        Intent chk = new Intent("com.motorola.stylus.CHECKLIST_NOTE");
                        chk.setClassName(TARGET_PKG, "com.motorola.stylus.note.checklist.ChecklistNoteActivity");
                        chk.putExtra("extra_note_name", openFile);
                        act.startActivity(chk);
                    } else if (newChecklist) {
                        Intent chk = new Intent("com.motorola.stylus.CHECKLIST_NOTE");
                        chk.setClassName(TARGET_PKG, "com.motorola.stylus.note.checklist.ChecklistNoteActivity");
                        act.startActivity(chk);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "handleWidgetRouteIntent launch ChecklistNoteActivity failed", t);
                }
            }
        });
    }
}
