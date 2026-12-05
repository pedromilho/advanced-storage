package pedro.advancedstorage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

record CatalogRecipeLayout(Cell[] slots,int regularRows,int dividerRow) {
    static final int COLUMNS=9;
    private static final int SIDE_COLUMNS=COLUMNS/2;
    static final int VISIBLE_ROWS=4;
    static final int SLOT_PITCH=60;
    static final int DIVIDER_X=(COLUMNS*SLOT_PITCH-4)/2;

    enum State { READY, UNAVAILABLE, TIER_LOCKED }
    record Cell(CatalogRecipeTabs.TieredRecipe entry,State state) {}

    static CatalogRecipeLayout arrange(List<CatalogRecipeTabs.TieredRecipe> recipes,int tier,
                                        Predicate<CatalogRecipeTabs.TieredRecipe> canCraft) {
        var ready=new ArrayList<CatalogRecipeTabs.TieredRecipe>();
        var unavailable=new ArrayList<CatalogRecipeTabs.TieredRecipe>();
        var locked=new ArrayList<CatalogRecipeTabs.TieredRecipe>();
        for(var recipe:recipes) {
            if(recipe.requiredTier()>tier) locked.add(recipe);
            else if(canCraft.test(recipe)) ready.add(recipe);
            else unavailable.add(recipe);
        }
        int regularRows=Math.max(Math.ceilDiv(ready.size(),SIDE_COLUMNS),Math.ceilDiv(unavailable.size(),SIDE_COLUMNS));
        int dividerRow=regularRows>0 && !locked.isEmpty()?regularRows:-1;
        int lockedStart=dividerRow>=0?dividerRow+1:regularRows;
        var slots=new Cell[lockedStart*COLUMNS+locked.size()];
        fill(slots,ready,State.READY,0,0,SIDE_COLUMNS);
        fill(slots,unavailable,State.UNAVAILABLE,0,SIDE_COLUMNS+1,SIDE_COLUMNS);
        fill(slots,locked,State.TIER_LOCKED,lockedStart,0,COLUMNS);
        return new CatalogRecipeLayout(slots,regularRows,dividerRow);
    }

    private static void fill(Cell[] slots,List<CatalogRecipeTabs.TieredRecipe> entries,State state,
                             int firstRow,int firstColumn,int columns) {
        for(int i=0;i<entries.size();i++) {
            int slot=(firstRow+i/columns)*COLUMNS+firstColumn+i%columns;
            slots[slot]=new Cell(entries.get(i),state);
        }
    }
}
