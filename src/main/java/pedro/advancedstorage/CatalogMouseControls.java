package pedro.advancedstorage;

import com.hypixel.hytale.server.core.Options;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import pedro.advancedstorage.ui.WindowsMouseInput;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Objects;

/** Converts local mouse gestures into changes to the Catalog's row viewport. */
final class CatalogMouseControls implements AutoCloseable {
    private static final int WHEEL_NOTCH = 120;
    private static final int ROWS_PER_NOTCH = 1;
    private static final int QUEUE_LIMIT = 64;

    private final CatalogSettingsPage page;
    private final WindowsMouseInput input;
    private final ArrayDeque<WindowsMouseInput.Sample> queue = new ArrayDeque<>();
    private boolean scheduled;
    private boolean closed;
    private boolean pointerButtonHeld;
    private boolean shiftButtonHeld;
    private int shiftGrid=-1;
    private int shiftSlot=-1;
    private long shiftReleasedAt;

    private volatile WindowsMouseInput.Sample pointer;
    private volatile int trackSegment = -1;
    private int grid = -1;
    private int slot = -1;
    private int wheelRemainder;
    private int scaleSegment = -1;
    private int scaleCursorY;
    private int scaleTrackHeight;
    private double pixelsPerUiUnit = 1;
    private int dragGrid = -1;
    private int dragStartRow;
    private int dragStartY;
    private double dragScale;
    private long suppressClickUntil;

    static int clientPid(PlayerRef player) {
        if(player==null || !System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows")) return -1;
        var options=Options.getOptionSet();
        if(options==null || !options.has(Options.SINGLEPLAYER)
            || !Objects.equals(options.valueOf(Options.OWNER_UUID),player.getUuid())) return -1;
        Integer pid=options.valueOf(Options.CLIENT_PID);
        return pid==null?-1:pid;
    }

    static CatalogMouseControls start(CatalogSettingsPage page,PlayerRef player) {
        int pid=clientPid(player);
        if(pid<=0) return null;
        try {
            return new CatalogMouseControls(page,pid);
        } catch(RuntimeException | LinkageError failure) {
            CatalogSettingsPage.LOGGER.atWarning().withCause(failure).log("Could not start local Catalog mouse input");
            return null;
        }
    }

    private CatalogMouseControls(CatalogSettingsPage page,int pid) {
        this.page=page;
        input=WindowsMouseInput.start(pid,this::receive);
    }

    private void receive(WindowsMouseInput.Sample sample) {
        pointer=sample;
        synchronized(queue) {
            if(closed) return;
            if(sample.leftDown()) pointerButtonHeld=trackSegment>=0;
            if(sample.leftUp() || sample.focusLost()) pointerButtonHeld=false;
            boolean movement=sample.motion() && pointerButtonHeld && !sample.leftDown() && !sample.leftUp();
            if(sample.wheelDelta()==0 && !sample.focusLost()
                && !sample.leftDown() && !sample.leftUp() && !movement) return;
            if(movement && motionOnly(queue.peekLast())) queue.removeLast();
            if(queue.size()==QUEUE_LIMIT) queue.removeFirst();
            queue.addLast(sample);
            if(scheduled) return;
            scheduled=true;
        }
        page.world.execute(this::drain);
    }

    private static boolean motionOnly(WindowsMouseInput.Sample sample) {
        return sample!=null && sample.motion() && sample.wheelDelta()==0
            && !sample.leftDown() && !sample.leftUp() && !sample.focusLost();
    }

    private void drain() {
        var samples=new ArrayDeque<WindowsMouseInput.Sample>();
        synchronized(queue) {
            scheduled=false;
            if(closed) return;
            samples.addAll(queue);
            queue.clear();
        }
        if(!page.active) return;
        var rail=page.scrollRail();
        int activeGrid=CatalogGestures.NETWORK;
        boolean storageVisible=page.selectedBench==null;
        if(!storageVisible) {
            dragGrid=-1;
            trackSegment=-1;
            wheelRemainder=0;
        }
        int target=rail.firstRow();
        for(var sample:samples) {
            if(sample.focusLost()) {
                shiftButtonHeld=false;
                shiftGrid=-1;
                page.endLocalQuickSweep();
                dragGrid=-1;
                trackSegment=-1;
                grid=-1;
                scaleSegment=-1;
                wheelRemainder=0;
                suppressClickUntil=0;
                continue;
            }
            if(dragGrid!=activeGrid) dragGrid=-1;
            if(sample.leftDown()) {
                suppressClickUntil=0;
                shiftGrid=-1;
                shiftButtonHeld=sample.shiftHeld() && trackSegment<0;
                // The native Shift-click packet handles the slot under the pointer on press.
                if(grid!=-1) startShiftSweep(grid,slot,false);
                if(storageVisible && rail.segmentTouchesThumb(trackSegment,CatalogSettingsPage.SCROLL_SEGMENTS)) {
                    dragGrid=activeGrid;
                    dragStartRow=target;
                    dragStartY=sample.cursorY();
                    dragScale=pixelsPerUiUnit;
                }
            }
            if(sample.leftUp()) {
                shiftButtonHeld=false;
                if(shiftGrid!=-1) {
                    shiftReleasedAt=System.nanoTime();
                    page.endLocalQuickSweep();
                }
            }
            if(dragGrid==activeGrid && (sample.motion() || sample.leftUp())) {
                target=rail.rowForDrag(dragStartRow,sample.cursorY()-dragStartY,dragScale);
            }
            if(sample.leftUp() && dragGrid==activeGrid) {
                dragGrid=-1;
                // The legacy button may also activate when the pointer is released over the track.
                suppressClickUntil=System.nanoTime()+500_000_000L;
            }
            if(storageVisible && sample.wheelDelta()!=0 && dragGrid<0 && (grid==activeGrid || trackSegment>=0)) {
                wheelRemainder+=sample.wheelDelta();
                int notches=wheelRemainder/WHEEL_NOTCH;
                wheelRemainder%=WHEEL_NOTCH;
                target=Math.max(0,Math.min(rail.maxFirstRow(),target-notches*ROWS_PER_NOTCH));
            }
        }
        if(target!=rail.firstRow()) page.scrollToRow(target);
    }

    private void startShiftSweep(int grid,int slot,boolean moveOrigin) {
        if(shiftButtonHeld && shiftGrid==-1 && page.beginLocalQuickSweep(grid,slot,moveOrigin)) {
            shiftGrid=grid;
            shiftSlot=slot;
            shiftReleasedAt=0;
        }
    }

    boolean handledShiftClick(CatalogInput event) {
        if(shiftGrid==-1 || event.right || event.dragRight || event.section==null) return false;
        if(!event.action.equals("pick") && !event.action.equals("double") && !event.action.equals("release")
            && !event.action.equals("press") && !event.action.equals("drop")) return false;
        if(shiftReleasedAt!=0 && System.nanoTime()-shiftReleasedAt>250_000_000L) return false;
        if(event.sourceSection!=null && event.sourceSlot!=null) {
            var source=page.gestures.sections.get(shiftGrid);
            if(source!=null && source.nativeId()==event.sourceSection && event.sourceSlot==shiftSlot) return true;
        }
        return event.section==shiftGrid && event.slot!=null && event.slot==shiftSlot
            && (event.action.equals("pick") || event.action.equals("double") || event.action.equals("release"));
    }

    void gridHover(int grid,int slot,boolean entered) {
        if(entered) {
            this.grid=grid;
            this.slot=slot;
            trackSegment=-1;
            startShiftSweep(grid,slot,true);
        } else if(this.grid==grid && this.slot==slot) {
            this.grid=-1;
        }
    }

    void trackHover(int segment,boolean entered) {
        if(!entered) {
            if(trackSegment==segment) trackSegment=-1;
            return;
        }
        grid=-1;
        trackSegment=segment;
        var position=pointer;
        if(position==null || position.focusLost()) return;
        int height=page.scrollRail().trackHeight();
        if(height==scaleTrackHeight && Math.abs(segment-scaleSegment)==1 && scaleSegment>=0) {
            double scale=(position.cursorY()-scaleCursorY)*(double)CatalogSettingsPage.SCROLL_SEGMENTS
                /((segment-scaleSegment)*height);
            if(scale>=0.5 && scale<=3) pixelsPerUiUnit=(pixelsPerUiUnit+scale)/2;
        }
        scaleSegment=segment;
        scaleCursorY=position.cursorY();
        scaleTrackHeight=height;
    }

    boolean consumeTrackClick() {
        if(dragGrid>=0 || System.nanoTime()<suppressClickUntil) {
            suppressClickUntil=0;
            return true;
        }
        return false;
    }

    @Override public void close() {
        synchronized(queue) {
            closed=true;
            queue.clear();
        }
        input.close();
    }
}
