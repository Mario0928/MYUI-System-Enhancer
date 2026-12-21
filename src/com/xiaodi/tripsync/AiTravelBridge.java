package com.xiaodi.tripsync;

import android.content.Context;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * In-process half of MotoTripSync, runs inside "AI出行" (com.motorola.cn.smartservice).
 *
 * It feeds trips into AI出行's own repository (TripDataRepo.insertOrUpdateTripData), the same call
 * the app uses when a user adds a trip by hand, so every side effect the app expects (calendar
 * event, widgets, notifications) is done by the app itself. AI出行's classes are reached only
 * through reflection so the module does not depend on its exact build.
 *
 * Trips that already exist (same number, departure time and type) are left untouched, which keeps
 * the rows the app fetched from 飞常准 intact. Nothing is ever deleted.
 */
public final class AiTravelBridge {

    private static final String REPO = "com.motorola.cn.smartservice.trip.database.TripDataRepo";
    private static final String BEAN = "com.motorola.cn.smartservice.trip.database.bean.TripDataBean";
    private static final String CONSTANT = "com.motorola.cn.smartservice.trip.utils.TripConstantKt";
    private static final String CONTINUATION = "kotlin.coroutines.Continuation";
    private static final String EMPTY_CONTEXT = "kotlin.coroutines.EmptyCoroutineContext";
    private static final String INTRINSICS = "kotlin.coroutines.intrinsics.IntrinsicsKt";
    private static final String FAILURE = "kotlin.Result$Failure";
    private static final long CALL_TIMEOUT_SECONDS = 120;

    private AiTravelBridge() {
    }

    /** Result of one sync run, for logs and the module status screen. */
    public static final class Result {
        public int inserted;
        public int existed;
        public int updated;
        public int failed;
        public long at;

        public String text() {
            return "新增 " + inserted + "，行程更新 " + updated + "，已存在 " + existed + "，失败 " + failed;
        }
    }

    /** Last finished run, shown by the module's status activity. */
    public static volatile Result last;

    /** Applies a payload. Blocking; call off the main thread. */
    public static Result apply(Context ctx, String payloadJson) {
        Result r = new Result();
        r.at = System.currentTimeMillis();
        List<TripModel.Trip> trips;
        Api api;
        try {
            trips = TripModel.parsePayload(payloadJson);
            api = new Api(ctx.getClassLoader());
        } catch (Throwable t) {
            TripModel.log("payload not usable: " + t);
            r.failed++;
            return r;
        }
        TripModel.log("applying payload: " + trips.size() + " trip(s)");
        for (TripModel.Trip t : trips) {
            try {
                if (t.type == 1 && "12306".equals(t.origin)) GateLookup.refresh(ctx, t);
                Object bean = api.beanCtor.newInstance();
                api.set(bean, "setTripType", t.type);
                api.set(bean, "setDataSource", 0);
                api.set(bean, "setFlightTrainNum", t.no);
                api.set(bean, "setStartTimeLong", t.start);
                api.set(bean, "setEndTimeLong", t.end);
                api.set(bean, "setFromLocation", t.from);
                api.set(bean, "setToLocation", t.to);
                api.set(bean, "setJsonContent", t.detail);
                List<?> existing = (List<?>) api.suspend(api.getTripData, api.repo, bean);
                boolean updating = existing != null && !existing.isEmpty();
                if (updating) {
                    if (existing.size() != 1 || t.type != 1 || !"12306".equals(t.origin)) {
                        r.existed++;
                        continue;
                    }
                    bean = existing.get(0);
                    String json = (String) api.beanC.getMethod("getJsonContent").invoke(bean);
                    if (!mergeTicketSeat(bean, json, t, api)) {
                        r.existed++;
                        continue;
                    }
                }
                Object ok = api.suspend(api.insertOrUpdate, api.repo, bean);
                if (Boolean.TRUE.equals(ok)) {
                    if (updating) r.updated++;
                    else r.inserted++;
                } else {
                    r.failed++;
                    TripModel.log("not added: " + TripModel.describe(t) + " -> " + ok);
                }
            } catch (Throwable e) {
                r.failed++;
                TripModel.log("failed: " + t.no + " " + t.start + " : " + e);
            }
        }
        if (r.inserted + r.updated > 0) {
            try {
                api.notifyChanged.invoke(null);
                TripModel.log("notified AI出行 that trips changed");
            } catch (Throwable e) {
                TripModel.log("notify failed: " + e);
            }
        }
        last = r;
        return r;
    }

    private static boolean mergeTicketSeat(Object bean, String json, TripModel.Trip trip, Api api) throws Exception {
        if (json == null || json.isEmpty()) return false;
        org.json.JSONObject old = new org.json.JSONObject(json);
        org.json.JSONObject current = new org.json.JSONObject(trip.detail);
        if (!"12306".equals(old.optString("source"))
                || !trip.from.equals(old.optString("departStation"))
                || !trip.to.equals(old.optString("arriveStation"))
                || (current.optString("seatNumber").isEmpty() && current.optString("ticketGate").isEmpty())) return false;
        boolean changed = false;
        for (String field : new String[]{"compartment", "seatNumber", "seatType", "ticketGate"}) {
            String value = current.optString(field);
            if (!value.isEmpty() && !value.equals(old.optString(field))) {
                old.put(field, value);
                changed = true;
            }
        }
        if (changed) api.set(bean, "setJsonContent", old.toString());
        return changed;
    }

    /** True when AI出行's classes look the way this bridge expects; used for a startup self-check. */
    public static boolean selfCheck(Context ctx) {
        try {
            new Api(ctx.getClassLoader());
            return true;
        } catch (Throwable t) {
            TripModel.log("self-check failed: " + t);
            return false;
        }
    }

    // ------------------------------------------------------------------ reflection helpers

    private static final class Api {
        final Object repo;
        final java.lang.reflect.Constructor<?> beanCtor;
        final Class<?> beanC;
        final Class<?> contC;
        final Object emptyCtx;
        final Object suspended;
        final Method getTripData;
        final Method insertOrUpdate;
        final Method notifyChanged;

        Api(ClassLoader cl) throws Exception {
            Class<?> repoC = Class.forName(REPO, false, cl);
            Class<?> companion = Class.forName(REPO + "$Companion", false, cl);
            Object companionInstance = null;
            for (Field f : repoC.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) && companion.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    companionInstance = f.get(null);
                    if (companionInstance != null) break;
                }
            }
            if (companionInstance == null) throw new IllegalStateException("Repository companion unavailable");
            repo = companion.getMethod("getInstance").invoke(companionInstance);
            beanC = Class.forName(BEAN, false, cl);
            beanCtor = beanC.getConstructor();
            contC = Class.forName(CONTINUATION, false, cl);
            Class<?> ec = Class.forName(EMPTY_CONTEXT, false, cl);
            Field ef = ec.getDeclaredField("INSTANCE");
            ef.setAccessible(true);
            emptyCtx = ef.get(null);
            Method sm = Class.forName(INTRINSICS, false, cl).getMethod("getCOROUTINE_SUSPENDED");
            sm.setAccessible(true);
            suspended = sm.invoke(null);
            getTripData = repoC.getMethod("getTripData", beanC, contC);
            insertOrUpdate = repoC.getMethod("insertOrUpdateTripData", beanC, contC);
            notifyChanged = Class.forName(CONSTANT, false, cl).getMethod("notifyTripDataChanged");
        }

        void set(Object bean, String name, Object value) throws Exception {
            beanC.getMethod(name, value instanceof Integer ? int.class
                    : value instanceof Long ? long.class : String.class).invoke(bean, value);
        }

        /** Calls a suspend function with a throw-away continuation and waits for its result. */
        Object suspend(Method m, Object target, Object arg) throws Exception {
            final CountDownLatch latch = new CountDownLatch(1);
            final Object[] out = new Object[1];
            final Throwable[] err = new Throwable[1];
            Object cont = Proxy.newProxyInstance(contC.getClassLoader(), new Class<?>[]{contC},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            String n = method.getName();
                            if ("resumeWith".equals(n)) {
                                out[0] = args[0];
                                latch.countDown();
                            } else if ("getContext".equals(n)) {
                                return emptyCtx;
                            } else if ("toString".equals(n)) {
                                return "MotoTripSyncContinuation";
                            } else if ("hashCode".equals(n)) {
                                return System.identityHashCode(proxy);
                            } else if ("equals".equals(n)) {
                                return proxy == args[0];
                            }
                            return null;
                        }
                    });
            Object ret;
            try {
                ret = m.invoke(target, arg, cont);
            } catch (InvocationTargetException e) {
                Throwable c = e.getCause();
                err[0] = c == null ? e : c;
                throw new Exception(m.getName() + " threw " + err[0], err[0]);
            }
            if (ret != suspended) {
                // Completed without really suspending: Kotlin hands the value back directly.
                return unwrap(ret, m.getName());
            }
            if (!latch.await(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new Exception(m.getName() + " timed out");
            }
            return unwrap(out[0], m.getName());
        }

        private Object unwrap(Object r, String name) throws Exception {
            if (r != null && FAILURE.equals(r.getClass().getName())) {
                Field f = r.getClass().getDeclaredField("exception");
                f.setAccessible(true);
                Throwable t = (Throwable) f.get(r);
                throw new Exception(name + " failed: " + t, t);
            }
            return r;
        }
    }
}
