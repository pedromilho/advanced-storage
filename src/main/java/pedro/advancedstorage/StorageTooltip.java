package pedro.advancedstorage;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemQuality;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.ui.*;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import pedro.advancedstorage.ui.GridViewport;
import pedro.advancedstorage.ui.TooltipPlacement;

/** Page-owned replacement: never creates the client's global ItemTooltipLayer. */
public final class StorageTooltip {
    public record Content(String name,String id,String quality,String skin,boolean showQuality,String description,String stats) {}
    private record NetworkContent(Content item,EquivalencyEmc.Values emc) {}
    private Integer grid,slot;
    private Content mounted;
    private EquivalencyEmc.Values mountedEmc;
    private NetworkContent networkMounted;
    private String geometry="";
    static final String UI_DOCUMENT="AdvancedStorage/StorageTooltip.ui";
    private static final String PAGE_HOST="#PageTooltipHost ";
    private static final String NETWORK_GRID="#Stored";
    private static final String EMPTY_TOOLTIP="\u200B";
    private static final int BODY_LINE_HEIGHT=22;
    private static final int DESCRIPTION_PADDING=12;
    private static final int MAX_DESCRIPTION_LINES=3;
    private static final int STYLED_WIDTH=336;
    private static final int STYLED_PADDING=20;
    // Convert the 16 px label's inner width to the 14 px wrapping estimate.
    private static final int STYLED_TEXT_WIDTH=(STYLED_WIDTH-2*STYLED_PADDING)*14/16;
    private static final Pattern FORMATTING_TAG=Pattern.compile("</?(?:i|b|u|color)(?:\\s+[^<>]*)?>",Pattern.CASE_INSENSITIVE);
    private static final Pattern DESCRIPTION_REFERENCE=Pattern.compile("<(item|msg)\\s+([^<>]*?)/\\s*>",Pattern.CASE_INSENSITIVE);
    private static final Pattern REFERENCE_ATTRIBUTE=Pattern.compile(
        "(?:^|\\s)(is|key|displayName)\\s*=\\s*([\"'])(.*?)\\2",Pattern.CASE_INSENSITIVE);
    private static final int MAX_MESSAGE_REFERENCE_DEPTH=6;
    private boolean visible;
    private boolean styled;
    public void hover(int grid,int slot) {this.grid=grid;this.slot=slot;}
    public void exit(int grid,int slot) {if(Objects.equals(this.grid,grid) && Objects.equals(this.slot,slot)) clear();}
    public void clear() {grid=null;slot=null;}
    public void hide(UICommandBuilder commands) {
        clear();
        hideCard(commands);
        hideNetworkTooltip(commands);
    }
    private void hideCard(UICommandBuilder commands) {
        if(visible)commands.set(PAGE_HOST+"#StorageTooltip.Visible",false);
        visible=false;mounted=null;
    }
    void invalidate(UICommandBuilder commands) {
        hide(commands);
        geometry="";
    }

    void primeNetworkTooltip(UICommandBuilder commands) {
        clear();
        hideCard(commands);
        networkMounted=null;
        // Give the client a tooltip at mouse entry so it starts the hover timer before the slot event arrives.
        commands.set(NETWORK_GRID+".TextTooltipStyle",Value.ref(UI_DOCUMENT,"IdleItemTooltip"));
        commands.set(NETWORK_GRID+".TooltipText",EMPTY_TOOLTIP);
    }

    private void hideNetworkTooltip(UICommandBuilder commands) {
        if(networkMounted==null) return;
        commands.set(NETWORK_GRID+".TextTooltipStyle",Value.ref(UI_DOCUMENT,"IdleItemTooltip"));
        commands.set(NETWORK_GRID+".TooltipTextSpans",Message.raw(EMPTY_TOOLTIP));
        networkMounted=null;
    }

    private void renderNetworkTooltip(UICommandBuilder commands,ItemStack stack,Content item,long quantity) {
        hideCard(commands);
        var current=new NetworkContent(item,EquivalencyEmc.values(stack.getItemId(),quantity));
        if(current.equals(networkMounted)) return;
        commands.set(NETWORK_GRID+".TextTooltipStyle",Value.ref(UI_DOCUMENT,"ItemTooltip"+item.skin()));
        commands.set(NETWORK_GRID+".TooltipTextSpans",itemText(stack,item,current.emc()));
        networkMounted=current;
    }
    private static String translated(String language,String key,String fallback) {
        if(key==null || key.isEmpty()) return fallback;
        String value=I18nModule.get().getMessage(language,key);
        if(value==null) value=I18nModule.get().getMessage("en-US",key);
        return value==null?fallback:value;
    }

    private static String resolveDescription(String language,String text,int remaining) {
        return DESCRIPTION_REFERENCE.matcher(text).replaceAll(match->Matcher.quoteReplacement(
            resolveDescriptionReference(language,match.group(1),match.group(2),remaining)));
    }

    private static String resolveDescriptionReference(String language,String tag,String attributes,int remaining) {
        String itemId="",messageKey="",displayName="";
        var matcher=REFERENCE_ATTRIBUTE.matcher(attributes);
        while(matcher.find()) {
            switch(matcher.group(1).toLowerCase(Locale.ROOT)) {
                case "is" -> itemId=matcher.group(3);
                case "key" -> messageKey=matcher.group(3);
                case "displayname" -> displayName=matcher.group(3);
            }
        }
        if(tag.equalsIgnoreCase("item")) {
            if(!displayName.isBlank()) return displayName;
            if(itemId.isBlank()) return "";
            var reference=Item.getAssetMap().getAsset(itemId);
            String key=reference==null || reference==Item.UNKNOWN?"server.items."+itemId+".name":reference.getTranslationKey();
            return translated(language,key,itemId.replace('_',' '));
        }
        if(remaining==0 || messageKey.isBlank()) return "";
        return resolveDescription(language,translated(language,messageKey,""),remaining-1);
    }
    private static String number(double value) {return String.format(Locale.US,value==Math.rint(value)?"%.0f":"%.1f",value);}

    private static ItemQuality itemQuality(ItemStack stack) {
        var quality=ItemQuality.getAssetMap().getAsset(stack.getQualityIndex());
        return quality==null?ItemQuality.DEFAULT_ITEM_QUALITY:quality;
    }

    public static Content content(ItemStack stack,String language,Long stored) {
        var item=stack.getItem();
        var quality=itemQuality(stack);
        String skin=quality.getId();
        if(!Set.of("Common","Debug","Developer","Epic","Junk","Legendary","Rare","Technical","Template","Tool","Uncommon").contains(skin)) skin="Common";
        String description=stored!=null?String.format(Locale.US,"%,d stored.",stored)
            :resolveDescription(language,translated(language,item.getDescriptionTranslationKey(),""),MAX_MESSAGE_REFERENCE_DEPTH);
        var stats=new ArrayList<String>();
        if(item.getArmor()!=null) stats.add("Defense: "+number(item.getArmor().getBaseDamageResistance()));
        if(item.getWeapon()!=null && item.getWeapon().getBasicDamageBreakdown()!=null)
            for(var damage:item.getWeapon().getBasicDamageBreakdown().entries())
                stats.add(translated(language,damage.labelKey(),"Damage")+": "+number(damage.min())+(damage.min()!=damage.max()?" - "+number(damage.max()):""));
        if(stack.getMaxDurability()>0) stats.add("Durability: "+number(stack.getDurability())+" / "+number(stack.getMaxDurability()));
        return new Content(translated(language,item.getTranslationKey(),stack.getItemId()),"ID: "+stack.getItemId(),
            translated(language,quality.getLocalizationKey(),quality.getId()),skin,quality.isVisibleQualityLabel(),description,String.join("\n",stats));
    }
    private static void anchor(UICommandBuilder commands,String selector,int left,int top,int width,int height) {
        var a=new Anchor();a.setLeft(Value.of(left));a.setTop(Value.of(top));a.setWidth(Value.of(width));a.setHeight(Value.of(height));commands.setObject(selector+".Anchor",a);
    }
    static List<String> wrapBody(String text,int width) {
        String plain=FORMATTING_TAG.matcher(text).replaceAll("").strip();
        if(plain.isEmpty()) return List.of();
        var lines=new ArrayList<String>();
        for(String paragraph:plain.split("\\R",-1)) {
            paragraph=paragraph.strip();
            if(paragraph.isEmpty()) {
                lines.add("");
                continue;
            }
            int start=0;
            while(start<paragraph.length()) {
                int end=start;
                int lastSpace=-1;
                int used=0;
                while(end<paragraph.length()) {
                    int glyph=paragraph.codePointAt(end);
                    if(Character.isWhitespace(glyph)) lastSpace=end;
                    int next=used+bodyGlyphWidth(glyph);
                    if(next>width && end>start) break;
                    used=next;
                    end+=Character.charCount(glyph);
                }
                if(end<paragraph.length() && lastSpace>start) end=lastSpace;
                lines.add(paragraph.substring(start,end).stripTrailing());
                start=end;
                while(start<paragraph.length() && Character.isWhitespace(paragraph.codePointAt(start)))
                    start+=Character.charCount(paragraph.codePointAt(start));
            }
        }
        return lines;
    }
    static List<String> descriptionPreview(String text,int width,int maxLines) {
        var lines=wrapBody(text,width);
        if(lines.size()<=maxLines) return lines;

        var preview=new ArrayList<>(lines.subList(0,maxLines));
        while(preview.size()>1 && preview.getLast().isEmpty()) preview.removeLast();
        String last=preview.removeLast();
        int used=last.codePoints().map(StorageTooltip::bodyGlyphWidth).sum()+bodyGlyphWidth('…');
        int end=last.length();
        while(used>width && end>0) {
            int glyph=last.codePointBefore(end);
            used-=bodyGlyphWidth(glyph);
            end-=Character.charCount(glyph);
        }
        preview.add(last.substring(0,end).stripTrailing()+"…");
        return preview;
    }
    private static int bodyGlyphWidth(int glyph) {
        // Budget generously for the client's proportional 14 px font.
        if(Character.isWhitespace(glyph) || "ilI.,:;!'|`".indexOf(glyph)>=0) return 6;
        if(glyph>127 || "mMwW@%".indexOf(glyph)>=0) return 16;
        return Character.isUpperCase(glyph)?12:10;
    }

    static Message itemText(ItemStack stack,Content item) {
        return itemText(stack,item,EquivalencyEmc.values(stack.getItemId(),stack.getQuantity()));
    }

    private static Message itemText(ItemStack stack,Content item,EquivalencyEmc.Values emc) {
        return itemText(stack,item,descriptionPreview(item.description(),STYLED_TEXT_WIDTH,MAX_DESCRIPTION_LINES),item.stats(),emc.text());
    }

    private static Message itemText(ItemStack stack,Content item,List<String> description,String stats,String emc) {
        var name=Message.raw(item.name()).bold(true);
        var color=itemQuality(stack).getTextColor();
        if(color!=null) {
            name.color(new java.awt.Color(Byte.toUnsignedInt(color.red),Byte.toUnsignedInt(color.green),Byte.toUnsignedInt(color.blue)));
        }
        var text=Message.join(name);
        if(item.showQuality()) text.insert(Message.raw("  •  "+item.quality()).color("#c9d2dd"));
        text.insert(Message.raw("\n"+item.id()).italic(true).color("#838383"));
        if(!description.isEmpty()) text.insert(Message.raw("\n\n"+String.join("\n",description)).color("#a1a4ab"));
        if(!stats.isBlank()) text.insert(Message.raw("\n\n"+stats).color("#bca57a"));
        if(!emc.isEmpty()) text.insert(Message.raw("\n\n"+emc).color("#FFD700"));
        return text;
    }

    public void render(CatalogSettingsPage page,UICommandBuilder commands) {
        ItemStack stack=null;
        if(grid!=null && slot!=null && !page.gestures.holding()) {
            var section=page.gestures.sections.get(grid);
            if(section!=null && slot>=0 && slot<section.container().getCapacity()) {
                stack=!page.archive && grid==CatalogGestures.NETWORK
                    ?page.gestures.shown(grid,slot):section.container().getItemStack(slot.shortValue());
            }
        }
        if(ItemStack.isEmpty(stack)) {
            hideCard(commands);
            hideNetworkTooltip(commands);
            return;
        }
        if(!page.archive && grid==CatalogGestures.NETWORK) {
            long stored=0;
            for(var entry:page.displayedNetworkTotals) if(entry.template.isStackableWith(stack)) stored+=entry.count;
            // Use the displayed quantity even when the seals hold more than one transferable stack.
            renderNetworkTooltip(commands,stack,content(stack,page.tooltipLanguage(),stored),stored>0?stored:stack.getQuantity());
            return;
        }
        hideNetworkTooltip(commands);
        var current=content(stack,page.tooltipLanguage(),null);
        int rows=(page.inventory.getCapacity()+8)/9;
        boolean network=grid==CatalogGestures.NETWORK;
        boolean benches=grid==CatalogGestures.BENCHES;
        int step=benches?CatalogSettingsPage.BENCH_SLOT_PITCH:page.archive || network?60:52;
        int columns=benches?CatalogSettingsPage.BENCH_COLUMNS:page.archive && network?SealData.ARCHIVE_SLOTS:9;
        int x=page.archive || network?17:591;
        int y=page.archive?(network?55:147):153;
        if(grid==CatalogGestures.HOTBAR) y=page.archive?147+rows*60+26:387;
        if(benches) {
            x+=CatalogSettingsPage.BENCH_LEFT_INSET;
            y=521;
        }
        if(grid==CatalogGestures.BACKPACK) y=page.archive?147+rows*60+26+56+26:461+(page.benchWindow==null?0:186);
        int cellSize=page.archive?56:step;
        var cell=new GridViewport.Cell(x+slot%columns*step,y+slot/columns*step,cellSize,cellSize);
        int panelWidth=page.archive?630:1120;
        int panelHeight=page.archive?246+rows*60+(page.backpack==null || page.backpack.getCapacity()==0?0:26+Math.min(180,((page.backpack.getCapacity()+8)/9)*60))+(page.notice.isEmpty()?0:26):page.catalogHeight();
        var emc=EquivalencyEmc.values(stack.getItemId(),stack.getQuantity());
        if(network || benches) renderStyled(commands,stack,current,emc,cell,panelWidth,panelHeight,page.archive);
        else renderPlayerTooltip(commands,current,emc,cell,panelWidth,panelHeight,page.archive);
    }

    private void renderStyled(UICommandBuilder commands,ItemStack stack,Content current,EquivalencyEmc.Values emc,GridViewport.Cell cell,
                              int panelWidth,int panelHeight,boolean topLeft) {
        selectStyle(commands,true);
        String emcText=emc.text();
        var description=descriptionPreview(current.description(),STYLED_TEXT_WIDTH,MAX_DESCRIPTION_LINES);
        var stats=wrapBody(current.stats(),STYLED_TEXT_WIDTH);
        String title=current.name()+(current.showQuality()?"  •  "+current.quality():"");
        int lines=wrapBody(title,STYLED_TEXT_WIDTH).size()+wrapBody(current.id(),STYLED_TEXT_WIDTH).size();
        if(!description.isEmpty()) lines+=1+description.size();
        if(!stats.isEmpty()) lines+=1+stats.size();
        if(!emcText.isEmpty()) lines+=1+wrapBody(emcText,STYLED_TEXT_WIDTH).size();
        int height=STYLED_PADDING*2+lines*BODY_LINE_HEIGHT;
        var box=TooltipPlacement.place(cell,STYLED_WIDTH,height,panelWidth,panelHeight,true);
        String nextGeometry=panelWidth+":"+panelHeight+":"+box.left()+":"+box.top()+":"+height;
        if(!nextGeometry.equals(geometry)) {
            positionCard(commands,box,panelWidth,panelHeight,topLeft);
            geometry=nextGeometry;
        }
        if(!current.equals(mounted) || !emc.equals(mountedEmc)) {
            commands.set(PAGE_HOST+"#StorageTooltip.Background",Value.ref(UI_DOCUMENT,"Body"+current.skin()));
            commands.set(PAGE_HOST+"#StorageTooltipStyledText.TextSpans",itemText(stack,current,description,String.join("\n",stats),emcText));
            mounted=current;
            mountedEmc=emc;
        }
        showCard(commands);
    }

    private void renderPlayerTooltip(UICommandBuilder commands,Content current,EquivalencyEmc.Values emc,GridViewport.Cell cell,
                                     int panelWidth,int panelHeight,boolean archive) {
        selectStyle(commands,false);
        int width=Math.min(480,Math.max(320,Math.max(current.name.length()*10+48,current.id.length()*7+48)));
        var statLines=wrapBody(current.stats,width-52);
        int statsHeight=statLines.isEmpty()?0:17+statLines.size()*BODY_LINE_HEIGHT;
        var emcLines=wrapBody(emc.text(),width-52);
        int emcHeight=emcLines.isEmpty()?0:8+emcLines.size()*BODY_LINE_HEIGHT;
        int idHeight=18*Math.max(1,(int)Math.ceil(current.id.length()/((width-48)/7.0)));
        int headerHeight=Math.max(24,20*(int)Math.ceil(current.name.length()*9.0/Math.max(100,width-48-(current.showQuality?current.quality.length()*7+5:0))));
        int baseHeight=headerHeight+idHeight+45+statsHeight+emcHeight;
        int descriptionLimit=archive?MAX_DESCRIPTION_LINES
            :Math.clamp((cell.y()-TooltipPlacement.SLOT_GAP-baseHeight-DESCRIPTION_PADDING)/BODY_LINE_HEIGHT,1,MAX_DESCRIPTION_LINES);
        var descriptionLines=descriptionPreview(current.description,width-52,descriptionLimit);
        int descriptionHeight=descriptionLines.isEmpty()?0:DESCRIPTION_PADDING+descriptionLines.size()*BODY_LINE_HEIGHT;
        int height=baseHeight+descriptionHeight;
        var box=TooltipPlacement.place(cell,width,height,panelWidth,panelHeight,archive || emcHeight>0);
        String nextGeometry=panelWidth+":"+panelHeight+":"+box.left()+":"+box.top()+":"+width+":"+height
            +":"+box.arrowLeft()+":"+box.below()+":"+headerHeight+":"+idHeight+":"+descriptionHeight+":"+statsHeight+":"+emcHeight;
        boolean moved=!nextGeometry.equals(geometry);
        if(moved) {
            positionCard(commands,box,panelWidth,panelHeight,archive);
            var arrow=new Anchor();arrow.setLeft(Value.of(box.arrowLeft()));
            if(box.below()) arrow.setTop(Value.of(-8));
            else arrow.setBottom(Value.of(-8));
            arrow.setWidth(Value.of(33));arrow.setHeight(Value.of(24));commands.setObject(PAGE_HOST+"#StorageTooltipArrow.Anchor",arrow);
            for(var entry:Map.of("#StorageTooltipHeader",headerHeight,"#StorageTooltipId",idHeight,"#StorageTooltipDescriptionGroup",descriptionHeight,
                "#StorageTooltipStatsGroup",statsHeight,"#StorageTooltipEmc",emcHeight).entrySet()) {
                var a=new Anchor();a.setHeight(Value.of(entry.getValue()));commands.setObject(PAGE_HOST+entry.getKey()+".Anchor",a);
            }
            geometry=nextGeometry;
        }
        boolean contentChanged=!current.equals(mounted);
        if(moved || contentChanged) {
            commands.set(PAGE_HOST+"#StorageTooltipArrow.Background",Value.ref(UI_DOCUMENT,(box.below()?"ArrowUp":"Arrow")+current.skin));
            commands.set(PAGE_HOST+"#StorageTooltipDescription.Text",String.join("\n",descriptionLines));commands.set(PAGE_HOST+"#StorageTooltipDescriptionGroup.Visible",!descriptionLines.isEmpty());
        }
        if(contentChanged) {
            commands.set(PAGE_HOST+"#StorageTooltipName.Text",current.name);commands.set(PAGE_HOST+"#StorageTooltipId.Text",current.id);
            commands.set(PAGE_HOST+"#StorageTooltipQuality.Text",current.quality);commands.set(PAGE_HOST+"#StorageTooltipQuality.Visible",current.showQuality);
            commands.set(PAGE_HOST+"#StorageTooltipStats.Text",String.join("\n",statLines));commands.set(PAGE_HOST+"#StorageTooltipStatsGroup.Visible",!statLines.isEmpty());
            commands.set(PAGE_HOST+"#StorageTooltip.Background",Value.ref(UI_DOCUMENT,"Body"+current.skin));
            commands.set(PAGE_HOST+"#StorageTooltipName.Style",Value.ref(UI_DOCUMENT,"Name"+current.skin));
            mounted=current;
        }
        if(contentChanged || !emc.equals(mountedEmc)) {
            commands.set(PAGE_HOST+"#StorageTooltipEmc.Visible",!emcLines.isEmpty());
            if(!emcLines.isEmpty()) commands.set(PAGE_HOST+"#StorageTooltipEmc.Text",String.join("\n",emcLines));
            mountedEmc=emc;
        }
        showCard(commands);
    }

    private void selectStyle(UICommandBuilder commands,boolean useStyled) {
        if(styled==useStyled) return;
        commands.set(PAGE_HOST+"#StorageTooltipContent.Visible",!useStyled);
        commands.set(PAGE_HOST+"#StorageTooltipArrow.Visible",!useStyled);
        commands.set(PAGE_HOST+"#StorageTooltipStyledText.Visible",useStyled);
        styled=useStyled;
        mounted=null;
        geometry="";
    }

    private static void positionCard(UICommandBuilder commands,TooltipPlacement.Box box,
                                     int panelWidth,int panelHeight,boolean topLeft) {
        var canvas=new Anchor();
        canvas.setWidth(Value.of(panelWidth));
        canvas.setHeight(Value.of(panelHeight));
        if(topLeft) {
            canvas.setLeft(Value.of(0));
            canvas.setTop(Value.of(0));
        }
        commands.setObject(PAGE_HOST+"#StorageTooltipCanvas.Anchor",canvas);
        anchor(commands,PAGE_HOST+"#StorageTooltip",box.left(),box.top(),box.width(),box.height());
    }

    private void showCard(UICommandBuilder commands) {
        if(!visible) commands.set(PAGE_HOST+"#StorageTooltip.Visible",true);
        visible=true;
    }
}
