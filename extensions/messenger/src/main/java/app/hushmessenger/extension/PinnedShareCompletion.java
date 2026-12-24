/* SPDX-License-Identifier: GPL-3.0-only */
package app.hushmessenger.extension;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.Future;

/** Presentation-only, bounded share recipient completion for the verified stock 591 route. */
public final class PinnedShareCompletion {
    private static final String KEY="com.facebook.messaging.model.threadkey.ThreadKey";
    private static final String SUMMARY="com.facebook.messaging.model.threads.ThreadSummary";
    private static final String IMMUTABLE="com.google.common.collect.ImmutableList";
    private static final String FUTURE="com.google.common.util.concurrent.SettableFuture";
    private static final int MAX_PINS=32, MAX_ROWS=100;
    private static final long MAX_AGE_MS=300000;
    static final String INBOX = "sort_pinned_inbox", SHARE = "pinned_recent_share", SHARE_ORDER = "sort_pinned_share";
    private PinnedShareCompletion() {}

    static boolean sortAvailable() {
        return Settings.installed.contains(SHARE) && Settings.preferences != null
            && Settings.preferences.getBoolean(SHARE, false);
    }

    /** Pause does not erase choices. The parent switch, not the global runtime gate, owns this dependency. */
    static void normalizeSort() {
        if (Settings.preferences != null && Settings.installed.contains(SHARE)
                && !sortAvailable() && Settings.preferences.getBoolean(SHARE_ORDER, false))
            Settings.preferences.edit().putBoolean(SHARE_ORDER, false).apply();
    }

    private static String account() {
        android.content.Context context = Settings.appContext;
        return context == null ? null : LocalSearchStore.currentUser(context.getDatabasePath(LocalPins.KEY).getParentFile());
    }

    private static String sessionAccount(Object session) throws ReflectiveOperationException {
        if (!type(session, "com.facebook.auth.usersession.manager.FbUserSessionImpl")) return null;
        Object id = field(session, "A00");
        return id instanceof String ? (String) id : null;
    }
    private static Field field(Class<?> c,String n)throws ReflectiveOperationException {Field f=c.getDeclaredField(n);f.setAccessible(true);return f;}
    private static Object field(Object o,String n)throws ReflectiveOperationException{return field(o.getClass(),n).get(o);}
    private static Method method(Class<?> c,String n,Class<?>... p)throws ReflectiveOperationException{Method m=c.getDeclaredMethod(n,p);m.setAccessible(true);return m;}
    private static boolean type(Object o,String name){return o!=null&&name.equals(o.getClass().getName());}
    private static Object key(Object s)throws ReflectiveOperationException{if(!type(s,SUMMARY))return null;Object k=field(s,"A0f");return type(k,KEY)?k:null;}
    private static Object rowKey(Object row)throws ReflectiveOperationException{return type(row,"X.Rsd")?key(field(row,"A02")):null;}
    private static boolean pinned(Object s)throws ReflectiveOperationException{return type(s,SUMMARY)&&(field(s.getClass(),"A2T").getBoolean(s)||field(s.getClass(),"A2S").getBoolean(s));}
    // Exact stock inbox timestamp: MessengerThreadListTimestamp.A00 reads A0M:J and renders it via X.2qS.A02.
    private static long activity(Object s)throws ReflectiveOperationException{return field(s.getClass(),"A0M").getLong(s);}
    /** Store only native keys and pin flags from a loaded inbox, never chat names or message contents on disk. */
    private static Map<Object, Boolean> snapshot = Collections.emptyMap();
    private static String snapshotAccount;
    private static long snapshotAt;

    public static synchronized void observe(Object raw) {
        snapshot = Collections.emptyMap();
        snapshotAccount = null;
        snapshotAt = 0;
        try {
            if (!Settings.wouldUse(SHARE)) return;
            String user = account();
            if (user == null || !(raw instanceof Collection) || ((Collection<?>) raw).size() > 1000) return;
            Map<Object, Boolean> hints = new LinkedHashMap<>();
            Set<Object> keys = new HashSet<>();
            int index = 0, pins = 0;
            for (Object summary : (Collection<?>) raw) {
                Object key = key(summary);
                if (key == null || !keys.add(key)) return;
                boolean marked = pinned(summary);
                if (marked && (++pins > MAX_PINS || index >= MAX_ROWS)) return;
                if (index++ < MAX_ROWS) hints.put(key, marked);
            }
            if (!user.equals(account())) return;
            snapshot = Collections.unmodifiableMap(hints);
            snapshotAccount = user;
            snapshotAt = android.os.SystemClock.elapsedRealtime();
        } catch (Exception | LinkageError error) {
            Settings.hookFailedPrivately(SHARE, "Can't read the share recipient snapshot", error);
        }
    }

    private static synchronized Map<Object, Boolean> observed(String user) {
        long age = android.os.SystemClock.elapsedRealtime() - snapshotAt;
        return user != null && user.equals(snapshotAccount) && age >= 0 && age <= MAX_AGE_MS
            ? snapshot : Collections.emptyMap();
    }

    private static final class Candidate {
        final Object key,summary;final long time;final boolean nativePin;
        Candidate(Object key,Object summary,long time,boolean nativePin){this.key=key;this.summary=summary;this.time=time;this.nativePin=nativePin;}
    }
    /** Every key must still resolve exactly in the active share session's native cache. */
    private static Map<Object,Candidate> confirmed(Object session,Map<Object,Boolean> hints)throws ReflectiveOperationException{
        Map<Object,Candidate> result=new LinkedHashMap<>();if(session==null||hints.isEmpty())return result;
        ClassLoader cl=session.getClass().getClassLoader();Class<?> nsb=Class.forName("X.PTb",false,cl),cacheType=Class.forName("X.26x",false,cl),keyType=Class.forName(KEY,false,cl);
        Object cache=method(Class.forName("X.Gq9",false,cl),"A0X",nsb).invoke(null,session);
        if(!cacheType.isInstance(cache)){return result;}
        Method get=method(cacheType,"A07",keyType);
        for(Map.Entry<Object,Boolean> e:hints.entrySet())try{
            Object s=get.invoke(cache,e.getKey());boolean marked=e.getValue();
            if(s==null||!e.getKey().equals(key(s))){continue;}
            result.put(e.getKey(),new Candidate(e.getKey(),s,activity(s),marked&&pinned(s)));
        }catch(Exception|LinkageError ex){Settings.hookFailedPrivately(SHARE, "Can’t resolve the recipient in the current account", ex);}
        return result;
    }
    private static Object immutable(ClassLoader cl,Collection<?> rows)throws ReflectiveOperationException{
        Class<?> c=Class.forName(IMMUTABLE,false,cl);Object value=method(c,"copyOf",Collection.class).invoke(null,rows);if(!c.isInstance(value))throw new IllegalStateException("immutable factory");return value;
    }
    /** Reuse the exact native synchronous mapper with the original share mode booleans.
     *  Never block waiting for an unfinished Future or call a network endpoint. */
    private static List<?> mapMissing(Object pts,List<Object> missing,String origin,boolean modeA,boolean modeB)throws Exception{
        if(missing.isEmpty())return Collections.emptyList();ClassLoader cl=pts.getClass().getClassLoader();
        Class<?> li=Class.forName(IMMUTABLE,false,cl),ft=Class.forName(FUTURE,false,cl);
        Object future=method(Class.forName("X.5N7",false,cl),"A0h").invoke(null);
        if(!ft.isInstance(future)||!(future instanceof Future))throw new IllegalStateException("native future type");
        method(pts.getClass(),"A00",pts.getClass(),li,ft,String.class,int.class,boolean.class,boolean.class).invoke(null,pts,immutable(cl,missing),future,origin,missing.size(),modeA,modeB);
        Future<?> f=(Future<?>)future;if(!f.isDone()||f.isCancelled()){throw new IllegalStateException("native mapper unfinished");}
        Object mapped=f.get();if(!(mapped instanceof List)||((List<?>)mapped).size()>MAX_ROWS){throw new IllegalStateException("native mapper output");}
        return (List<?>)mapped;
    }
    /** Weak, identity-only record of one successful share operation; never holds inbox summaries or raw IDs. */
    private static WeakReference<Object> completedInput=new WeakReference<>(null);
    private static List<WeakReference<Object>> completedRows=Collections.emptyList();
    private static long completedAt;
    private static synchronized void resetOutput(){completedInput=new WeakReference<>(null);completedRows=Collections.emptyList();completedAt=0;}
    private static synchronized void rememberOutput(Object result,List<Object> rows){
        completedInput=new WeakReference<>(result);List<WeakReference<Object>> refs=new ArrayList<>();
        for(Object row:rows)refs.add(new WeakReference<>(row));completedRows=refs;completedAt=android.os.SystemClock.elapsedRealtime();
    }
    private static boolean freshOutput(){long age=android.os.SystemClock.elapsedRealtime()-completedAt;return completedAt>0&&age>=0&&age<=MAX_AGE_MS;}
    /** Exact v0.1.9 share-only seam, before the empty check and stock RVV filter. */
    public static Object complete(Object raw,Object pts,Object originalFuture,String origin,int requestLimit,boolean modeA,boolean modeB){
        if(!"recents".equals(origin))return raw;
        resetOutput();
        if(!Settings.enabled(SHARE))return raw;
        try{
            if(!type(pts,"X.Rf2")||!(raw instanceof List)||((List<?>)raw).size()>300||!type(originalFuture,FUTURE))return raw;
            Object session=field(pts,"A01");
            String user=sessionAccount(session);
            if(user==null || !user.equals(account()))return raw;
            Map<Object,Boolean> hints=observed(user);if(hints.isEmpty())return raw;
            Set<String> saved=LocalPins.savedForShare(user);
            if(saved==null)return raw;
            boolean localEnabled=Settings.wouldUse(LocalPins.KEY);
            Map<Object,Candidate> candidates=confirmed(session,hints);
            if(candidates.isEmpty())return raw;
            // Hush persists its local pins as ThreadKey.toString(). Never log those strings. Require unique exact matches
            // to keys from the currently loaded inbox and revalidated by the active-session cache.
            Map<String,Candidate> localMatches=new HashMap<>();Set<String> ambiguous=new HashSet<>();
            if(!saved.isEmpty())for(Candidate c:candidates.values()){
                String text=String.valueOf(c.key);if(!saved.contains(text))continue;
                if(localMatches.put(text,c)!=null)ambiguous.add(text);
            }
            if(!ambiguous.isEmpty()){return raw;}
            List<Candidate> nativePins=new ArrayList<>(),localPins=new ArrayList<>(),recent=new ArrayList<>();
            Set<Object> selected=new HashSet<>();
            for(Candidate c:candidates.values()){
                // Hush itself marks its saved rows. Do not interpret a stale local flag as a native pin when disabled.
                if(c.nativePin&&!localMatches.containsValue(c)){nativePins.add(c);selected.add(c.key);}
            }
            if(localEnabled)for(String text:saved){Candidate c=localMatches.get(text);if(c!=null&&selected.add(c.key))localPins.add(c);}
            if(nativePins.size()+localPins.size()>MAX_PINS){return raw;}
            for(Candidate c:candidates.values())if(!selected.contains(c.key)&&c.time>0){recent.add(c);selected.add(c.key);}
            // Use the same native timestamp displayed in the inbox; stable ties retain inbox order. No suggestions.
            recent.sort((a,b)->Long.compare(b.time,a.time));
            List<Candidate> order=new ArrayList<>(nativePins);order.addAll(localPins);
            // Reorder only the combined pinned group. Stable ties and unknown timestamps retain
            // the prior native-then-saved order. No mutation of pin storage, inbox rows or flags.
            if(sortAvailable() && Settings.preferences.getBoolean(SHARE_ORDER,false))
                order.sort((a,b)->Long.compare(Math.max(0L,b.time),Math.max(0L,a.time)));
            order.addAll(recent);
            if(order.isEmpty()||order.size()>MAX_ROWS)return raw;
            Map<Object,Object> mapped=new LinkedHashMap<>();
            for(Object row:(List<?>)raw){Object k=rowKey(row);if(k!=null&&selected.contains(k))mapped.putIfAbsent(k,row);}
            List<Object> missing=new ArrayList<>();
            for(Candidate c:order)if(!mapped.containsKey(c.key))missing.add(c.summary);
            if(!missing.isEmpty())try{
                for(Object row:mapMissing(pts,missing,origin,modeA,modeB)){
                    Object k=rowKey(row);if(k!=null&&selected.contains(k))mapped.putIfAbsent(k,row);
                }
            }catch(Exception|LinkageError ex){if(ex instanceof InterruptedException)Thread.currentThread().interrupt();Settings.hookFailedPrivately(SHARE, "Can’t map the share recipients", ex);return raw;}
            List<Object> output=new ArrayList<>();
            for(Candidate c:order){Object row=mapped.get(c.key);if(row!=null)output.add(row);}
            if(output.isEmpty())return raw;
            Object result=immutable(pts.getClass().getClassLoader(),output);rememberOutput(result,output);
            return result;
        }catch(Throwable t){resetOutput();Settings.hookFailedPrivately(SHARE, "Can’t order the share recipients", t);return raw;}
    }
    /** Grow only this exact candidate list's cap, never arbitrary native filter callers. */
    public static synchronized int displayLimit(Object session,Object rows,int stock){
        if(!Settings.enabled(SHARE)||session==null||!(rows instanceof List)||!freshOutput()||completedInput.get()!=rows)return stock;
        int count=((List<?>)rows).size();if(count<1||count>MAX_ROWS)return stock;
        int out=Math.max(stock,count);return out;
    }
    /** Shared publisher also handles unrelated modes. Suppress only named suggestion sections, and only if an actual
     * nonempty RECENTS section contains the very same native row objects accepted by our completion. This keeps
     * the native filter, story patch, search, errors, selection, and stock fallback untouched. */
    public static synchronized Object filterSections(Object model,Object raw){
        try{
            if(!Settings.enabled(SHARE)||!(raw instanceof List)||!freshOutput())return raw;
            Set<Object> identities=Collections.newSetFromMap(new IdentityHashMap<>());
            for(WeakReference<Object> ref:completedRows){Object row=ref.get();if(row!=null)identities.add(row);}
            if(identities.isEmpty())return raw;
            boolean found=false;List<Object> kept=new ArrayList<>();int removed=0;
            for(Object section:(List<?>)raw){
                if(!type(section,"X.ROA")){kept.add(section);continue;}
                Object kind=field(section,"A02");
                if("recents".equals(kind)){
                    Object rows=field(section,"A01");if(!(rows instanceof List)||((List<?>)rows).isEmpty())return raw;
                    for(Object row:(List<?>)rows)if(!identities.contains(row))return raw;
                    if(found)return raw;found=true;
                }
                if("suggested_top".equals(kind)||"suggested_bottom".equals(kind)){removed++;continue;}
                kept.add(section);
            }
            if(!found||!type(model,"X.RFo"))return raw;
            Object result=removed==0?raw:immutable(raw.getClass().getClassLoader(),kept);
            // Stock RJb would mark a trailing suggested_top as HAS_MORE_TO_LOAD. There is no suggestion
            // section to paginate in this mode; set the stock LOADED enum and let RJb publish normally.
            Class<?> state=Class.forName("com.facebook.messaging.sharing.broadcastflow.model.LoadMoreState",false,model.getClass().getClassLoader());
            Field loadMore=field(model.getClass(),"A07");
            Object loaded=field(state,"A03").get(null);
            if(loadMore.getType()!=state||!(loaded instanceof Enum)||!"LOADED".equals(((Enum<?>)loaded).name()))return raw;
            loadMore.set(model,loaded);
            return result;
        }catch(Throwable t){Settings.hookFailedPrivately(SHARE, "Can’t order the share recipients", t);return raw;}
    }
}
