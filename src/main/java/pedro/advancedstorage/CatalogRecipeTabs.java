package pedro.advancedstorage;

import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.bench.CraftingBench;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class CatalogRecipeTabs {
    record Category(String name,String icon,Set<String> tags) {
        boolean matches(BenchRequirement requirement) {
            return requirement.categories!=null && Arrays.stream(requirement.categories).anyMatch(tags::contains);
        }
    }

    record TieredRecipe(CraftingRecipe recipe,int requiredTier) {}
    record Tab(String name,String icon,List<TieredRecipe> recipes) {}

    private CatalogRecipeTabs() {}

    static List<Tab> load(ItemStack installed,String language) {
        var type=NetworkBenches.type(installed);
        if(type==null) return List.of(new Tab("","",List.of()));
        var bench=type.getBench();
        List<Category> categories=bench instanceof CraftingBench crafting && crafting.getCategories()!=null
            ?Arrays.stream(crafting.getCategories()).map(category->category(category,language)).toList():List.of();
        var recipeGroups=categories.stream().map(category->new ArrayList<TieredRecipe>()).toList();
        var otherRecipes=new ArrayList<TieredRecipe>();

        for(var recipe:NetworkBenches.recipes(installed,Integer.MAX_VALUE,"")) {
            var requirements=Arrays.stream(recipe.getBenchRequirement())
                .filter(requirement->bench.getId().equals(requirement.id) && bench.getType()==requirement.type)
                .toList();
            int firstBenchTier=requirements.stream().mapToInt(CatalogRecipeTabs::tier).min().orElseThrow();
            int firstCategoryTier=Integer.MAX_VALUE;
            boolean matched=false;
            for(int i=0;i<categories.size();i++) {
                var category=categories.get(i);
                var requiredTier=requirements.stream().filter(category::matches).mapToInt(CatalogRecipeTabs::tier).min();
                if(requiredTier.isPresent()) {
                    int tier=requiredTier.getAsInt();
                    recipeGroups.get(i).add(new TieredRecipe(recipe,tier));
                    firstCategoryTier=Math.min(firstCategoryTier,tier);
                    matched=true;
                }
            }
            // Keep an uncategorized unlock accessible if it precedes every named category.
            if(!matched || firstBenchTier<firstCategoryTier) otherRecipes.add(new TieredRecipe(recipe,firstBenchTier));
        }

        if(categories.isEmpty()) return List.of(new Tab("","",otherRecipes));
        var tabs=new ArrayList<Tab>();
        for(int i=0;i<categories.size();i++) {
            var category=categories.get(i);
            tabs.add(new Tab(category.name(),category.icon(),recipeGroups.get(i)));
        }
        if(!otherRecipes.isEmpty()) tabs.add(new Tab("Other","",otherRecipes));
        return tabs;
    }

    private static int tier(BenchRequirement requirement) {
        return Math.max(1,requirement.requiredTierLevel);
    }

    private static Category category(CraftingBench.BenchCategory category,String language) {
        var tags=new HashSet<String>();
        tags.add(category.getId());
        if(category.getItemCategories()!=null) {
            for(var child:category.getItemCategories()) tags.add(child.getId());
        }
        String key=category.getName();
        String name=key==null || key.isBlank()?null:I18nModule.get().getMessage(language,key);
        if(name==null && key!=null && !key.isBlank()) name=I18nModule.get().getMessage("en-US",key);
        if(name==null) name=key==null || key.isBlank()?category.getId().replace('_',' '):key;
        String icon=category.getIcon();
        return new Category(name,icon==null?"":icon,tags);
    }
}
