package com.fakeplayers;

import net.minecraft.block.BlockLeaves;
import net.minecraft.block.BlockLog;
import net.minecraft.block.BlockStone;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.EntityAIOpenDoor;
import net.minecraft.entity.ai.EntityAISwimming;
import net.minecraft.entity.ai.RandomPositionGenerator;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.passive.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.init.SoundEvents;
import net.minecraft.inventory.EntityEquipmentSlot;
import net.minecraft.inventory.ItemStackHelper;
import net.minecraft.item.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.pathfinding.PathNavigateGround;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.event.ForgeEventFactory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

public class EntityBot extends EntityCreature {
    private enum Mode { FREE, FOLLOW, STAY }

    private final NonNullList<ItemStack> inv = NonNullList.withSize(36, ItemStack.EMPTY);
    private Mode mode = Mode.FREE;
    private String leader = "";
    private String activity = "explorando";

    private BlockPos digging;
    private float digProgress;
    private int digTimeout;
    private EntityLivingBase prey;
    private final Deque<BlockPos> build = new ArrayDeque<>();
    private int eating, attackCooldown, greetTicks, pause, playerHits;
    private boolean builtTonight;

    public EntityBot(World world) {
        super(world);
        setSize(0.6F, 1.8F);
        enablePersistence();
        setAlwaysRenderNameTag(true);
        PathNavigateGround nav = (PathNavigateGround) getNavigator();
        nav.setBreakDoors(true);
        nav.setCanSwim(true);
        for (EntityEquipmentSlot s : EntityEquipmentSlot.values()) setDropChance(s, 0F);
    }

    @Override
    protected void initEntityAI() {
        tasks.addTask(0, new EntityAISwimming(this));
        tasks.addTask(1, new EntityAIOpenDoor(this, true));
    }

    @Override
    protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        getAttributeMap().registerAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).setBaseValue(1.0);
        getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(20.0);
        getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(0.3);
        getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(48.0);
    }

    // --- Órdenes por chat ---
    public void follow(EntityPlayer p) { mode = Mode.FOLLOW; leader = p.getName(); stopWork(); }
    public void stay() { mode = Mode.STAY; stopWork(); getNavigator().clearPath(); }
    public void free() { mode = Mode.FREE; }
    public String describe() { return activity; }

    // --- Cerebro ---
    @Override
    protected void updateAITasks() {
        if (attackCooldown > 0) attackCooldown--;
        if (ticksExisted % 10 == 0) equipBest();
        setSprinting(false);
        setSneaking(false);

        if (eating > 0) { finishEating(); return; }
        if (survive()) return;
        if (getHealth() < 15 && findFood() >= 0) { startEating(); return; }

        // Saludo agachándose cuando ve a un jugador
        EntityPlayer near = world.getClosestPlayerToEntity(this, 8);
        if (near != null && canEntityBeSeen(near)) {
            if (greetTicks == 0 && rand.nextInt(600) == 0) greetTicks = 30;
            if (greetTicks > 0 || rand.nextInt(100) < 3)
                getLookHelper().setLookPositionWithEntity(near, 30, 30);
        }
        if (greetTicks > 0) {
            greetTicks--;
            setSneaking((greetTicks / 5) % 2 == 0);
            getNavigator().clearPath();
            return;
        }

        if (mode == Mode.STAY) { activity = "esperando"; lookAround(); return; }
        if (mode == Mode.FOLLOW) { followLeader(); return; }

        if (world.isDaytime()) builtTonight = false;
        if (!build.isEmpty()) { continueBuilding(); return; }
        if (!world.isDaytime() && !builtTonight && canEdit() && countBlocks() >= 23) { planShelter(); return; }
        if (builtTonight) { activity = "esperando que amanezca"; lookAround(); return; }

        if (ticksExisted % 40 == 0) craft();
        if (collectItems()) return;
        if (digging != null) { dig(); return; }
        if (prey != null) { hunt(); return; }
        if (pause > 0) { pause--; lookAround(); return; }

        if (getNavigator().noPath() && ticksExisted % 20 == 0) chooseActivity();
        else if (!getNavigator().noPath()) travelLikeAPlayer();
    }

    private boolean survive() {
        EntityLivingBase threat = getRevengeTarget();
        if (threat instanceof EntityPlayer) {
            EntityPlayer p = (EntityPlayer) threat;
            if (p.isCreative() || playerHits < 3) threat = null;
        }
        if (threat == null || !threat.isEntityAlive() || getDistance(threat) > 16) {
            List<EntityCreature> mobs = world.getEntitiesWithinAABB(EntityCreature.class,
                    getEntityBoundingBox().grow(8, 3, 8), m -> m instanceof IMob && canEntityBeSeen(m)
                            && (m.getAttackTarget() == this || getDistance(m) < 4));
            threat = mobs.isEmpty() ? null : mobs.get(0);
        }
        if (threat == null) return false;
        stopWork();
        getLookHelper().setLookPositionWithEntity(threat, 60, 60);
        boolean creeper = threat instanceof EntityCreeper && getDistance(threat) < 5;
        if (getHealth() < 7 || creeper) {
            activity = "escapando!!";
            if (getNavigator().noPath()) {
                Vec3d away = RandomPositionGenerator.findRandomTargetBlockAwayFrom(this, 16, 7, threat.getPositionVector());
                if (away != null) getNavigator().tryMoveToXYZ(away.x, away.y, away.z, 1.0);
            }
            travelLikeAPlayer();
            if (!creeper && findFood() >= 0 && getDistance(threat) > 8) startEating();
        } else {
            activity = "peleando";
            fight(threat);
        }
        return true;
    }

    private void fight(EntityLivingBase t) {
        double d = getDistance(t);
        if (d > 2.5) {
            getNavigator().tryMoveToEntityLiving(t, 1.0);
            setSprinting(d > 4);
        } else {
            getNavigator().clearPath();
            getMoveHelper().strafe(-0.2F, rand.nextBoolean() ? 0.5F : -0.5F);
        }
        if (d < 3.2 && attackCooldown == 0 && canEntityBeSeen(t)) {
            if (onGround && rand.nextInt(3) == 0) getJumpHelper().setJumping(); // "crítico"
            attackEntityAsMob(t);
            attackCooldown = 12 + rand.nextInt(6);
        }
    }

    @Override
    public boolean attackEntityAsMob(Entity target) {
        swingArm(EnumHand.MAIN_HAND);
        float dmg = (float) getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).getAttributeValue();
        boolean hit = target.attackEntityFrom(DamageSource.causeMobDamage(this), dmg);
        if (hit && target instanceof EntityLivingBase)
            ((EntityLivingBase) target).knockBack(this, 0.4F, posX - target.posX, posZ - target.posZ);
        return hit;
    }

    @Override
    public boolean attackEntityFrom(DamageSource source, float amount) {
        boolean hurt = super.attackEntityFrom(source, amount);
        if (hurt && !world.isRemote && source.getTrueSource() instanceof EntityPlayer) {
            playerHits++;
            if (playerHits == 1 || playerHits == 3)
                BotManager.say(this, BotManager.pick("eh q haces", "por q me pegas??", "basta"), 10);
        }
        return hurt;
    }

    private void followLeader() {
        activity = "siguiendo a " + leader;
        EntityPlayer p = world.getPlayerEntityByName(leader);
        if (p == null) { mode = Mode.FREE; return; }
        double d = getDistance(p);
        if (d < 4) {
            getNavigator().clearPath();
            getLookHelper().setLookPositionWithEntity(p, 30, 30);
            setSneaking(p.isSneaking());
            return;
        }
        if (ticksExisted % 10 == 0) {
            if (d < 30) getNavigator().tryMoveToEntityLiving(p, 1.0);
            else {
                Vec3d v = RandomPositionGenerator.findRandomTargetBlockTowards(this, 16, 7, p.getPositionVector());
                if (v != null) getNavigator().tryMoveToXYZ(v.x, v.y, v.z, 1.0);
            }
        }
        if (d > 7) travelLikeAPlayer();
    }

    private void travelLikeAPlayer() {
        setSprinting(true);
        if (onGround && !isInWater() && rand.nextInt(25) == 0) getJumpHelper().setJumping();
    }

    private void lookAround() {
        if (rand.nextInt(30) == 0)
            getLookHelper().setLookPosition(posX + rand.nextInt(17) - 8, posY + getEyeHeight() + rand.nextInt(5) - 2,
                    posZ + rand.nextInt(17) - 8, 20, 20);
    }

    private void chooseActivity() {
        if (rand.nextInt(400) == 0)
            BotManager.say(this, BotManager.pick("alguien tiene comida?", "q lindo lugar", "alguien vio diamantes?",
                    "necesito hierro", "jaja casi me muero"), 10);
        if (findFood() < 0 && rand.nextInt(3) == 0) {
            List<EntityAnimal> animals = world.getEntitiesWithinAABB(EntityAnimal.class,
                    getEntityBoundingBox().grow(16, 5, 16),
                    a -> !a.isChild() && !a.hasCustomName()
                            && (a instanceof EntityCow || a instanceof EntityPig || a instanceof EntityChicken));
            if (!animals.isEmpty()) { prey = animals.get(0); return; }
        }
        if (canEdit()) {
            digging = findResource();
            if (digging != null) {
                digProgress = 0;
                digTimeout = 300;
                return;
            }
        }
        if (rand.nextInt(3) == 0) { pause = 30 + rand.nextInt(80); activity = "mirando"; return; }
        Vec3d v = RandomPositionGenerator.findRandomTarget(this, 24, 7);
        if (v != null) {
            activity = "explorando";
            getNavigator().tryMoveToXYZ(v.x, v.y, v.z, 1.0);
        }
    }

    private void hunt() {
        activity = "cazando comida";
        if (!prey.isEntityAlive() || getDistance(prey) > 24) { prey = null; return; }
        getLookHelper().setLookPositionWithEntity(prey, 60, 60);
        fight(prey);
    }

    // --- Minar y talar ---
    private boolean canEdit() {
        return BotConfig.modificarMundo && world.getGameRules().getBoolean("mobGriefing");
    }

    private BlockPos findResource() {
        BlockPos me = new BlockPos(this), best = null;
        for (BlockPos p : BlockPos.getAllInBoxMutable(me.add(-12, 0, -12), me.add(12, 4, 12))) {
            if (!world.isBlockLoaded(p)) continue;
            IBlockState s = world.getBlockState(p);
            boolean wanted = s.getBlock() instanceof BlockLog && isNaturalTree(p);
            if (!wanted && has(ItemPickaxe.class))
                wanted = s.getBlock() == Blocks.COAL_ORE || s.getBlock() == Blocks.IRON_ORE
                        || (countBlocks() < 32 && s.getBlock() == Blocks.STONE && s.getValue(BlockStone.VARIANT).isNatural());
            if (wanted && isExposed(p) && (best == null || getDistanceSq(p) < getDistanceSq(best)))
                best = p.toImmutable();
        }
        return best;
    }

    /** Evita romper casas: solo troncos con hojas naturales arriba. */
    private boolean isNaturalTree(BlockPos log) {
        for (int y = 0; y < 8; y++)
            for (EnumFacing f : EnumFacing.values()) {
                IBlockState s = world.getBlockState(log.up(y).offset(f));
                if (s.getBlock() instanceof BlockLeaves && s.getValue(BlockLeaves.DECAYABLE)) return true;
            }
        return false;
    }

    private boolean isExposed(BlockPos p) {
        for (EnumFacing f : EnumFacing.values()) {
            Material m = world.getBlockState(p.offset(f)).getMaterial();
            if (m == Material.AIR || m == Material.LEAVES || m == Material.PLANTS) return true;
        }
        return false;
    }

    private void dig() {
        IBlockState s = world.getBlockState(digging);
        float hardness = s.getBlockHardness(world, digging);
        if (--digTimeout <= 0 || s.getMaterial() == Material.AIR || hardness < 0 || !canEdit()) { stopWork(); return; }
        boolean wood = s.getBlock() instanceof BlockLog;
        activity = wood ? "talando" : "minando";
        getLookHelper().setLookPosition(digging.getX() + 0.5, digging.getY() + 0.5, digging.getZ() + 0.5, 60, 60);
        if (getDistanceSqToCenter(digging) > 20) {
            if (ticksExisted % 10 == 0)
                getNavigator().tryMoveToXYZ(digging.getX() + 0.5, digging.getY(), digging.getZ() + 0.5, 1.0);
            return;
        }
        getNavigator().clearPath();
        selectTool(wood ? ItemAxe.class : ItemPickaxe.class);
        ItemStack tool = getHeldItemMainhand();
        boolean harvest = s.getMaterial().isToolNotRequired() || tool.canHarvestBlock(s);
        float speed = Math.max(1F, tool.getDestroySpeed(s));
        digProgress += speed / hardness / (harvest ? 30F : 100F);
        if (ticksExisted % 5 == 0) swingArm(EnumHand.MAIN_HAND);
        world.sendBlockBreakProgress(getEntityId(), digging, (int) (digProgress * 10));
        if (digProgress >= 1F) {
            if (ForgeEventFactory.onEntityDestroyBlock(this, digging, s)) world.destroyBlock(digging, harvest);
            stopWork();
        }
    }

    private void stopWork() {
        if (digging != null) world.sendBlockBreakProgress(getEntityId(), digging, -1);
        digging = null;
        prey = null;
        build.clear();
    }

    // --- Refugio nocturno ---
    private void planShelter() {
        stopWork();
        getNavigator().clearPath();
        BlockPos c = new BlockPos(this);
        setPositionAndUpdate(c.getX() + 0.5, posY, c.getZ() + 0.5); // centrado para que entren las paredes
        for (int y = 0; y < 3; y++)
            for (int x = -1; x <= 1; x++)
                for (int z = -1; z <= 1; z++) {
                    boolean wall = y < 2 && (x != 0 || z != 0) && !(x == 0 && z == 1); // hueco de entrada
                    if (wall || y == 2) build.add(c.add(x, y, z));
                }
        builtTonight = true;
        BotManager.say(this, BotManager.pick("se hace de noche, me hago una casita", "noche, me encierro"), 10);
    }

    private void continueBuilding() {
        activity = "haciendo un refugio";
        if (ticksExisted % 6 != 0) return;
        BlockPos p = build.peek();
        getLookHelper().setLookPosition(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5, 90, 90);
        if (canEdit() && world.getBlockState(p).getMaterial().isReplaceable()) {
            for (ItemStack st : inv) {
                if (!isBuildingBlock(st)) continue;
                setItemStackToSlot(EntityEquipmentSlot.MAINHAND, st);
                IBlockState state = ((ItemBlock) st.getItem()).getBlock().getStateFromMeta(st.getMetadata());
                if (world.mayPlace(state.getBlock(), p, false, EnumFacing.UP, this)) {
                    world.setBlockState(p, state);
                    swingArm(EnumHand.MAIN_HAND);
                    playSound(state.getBlock().getSoundType().getPlaceSound(), 1F, 0.8F);
                    st.shrink(1);
                }
                break;
            }
        }
        build.poll();
    }

    // --- Inventario ---
    private static boolean isBuildingBlock(ItemStack s) {
        Item i = s.getItem();
        return !s.isEmpty() && (i == Item.getItemFromBlock(Blocks.COBBLESTONE)
                || i == Item.getItemFromBlock(Blocks.DIRT) || i == Item.getItemFromBlock(Blocks.PLANKS));
    }

    private int countBlocks() {
        int n = 0;
        for (ItemStack s : inv) if (isBuildingBlock(s)) n += s.getCount();
        return n;
    }

    private boolean has(Class<? extends Item> type) {
        for (ItemStack s : inv) if (!s.isEmpty() && type.isInstance(s.getItem())) return true;
        return false;
    }

    private int count(Item item) {
        int n = 0;
        for (ItemStack s : inv) if (s.getItem() == item) n += s.getCount();
        return n;
    }

    private void consume(Item item, int n) {
        for (ItemStack s : inv) {
            if (n <= 0) return;
            if (s.getItem() == item) {
                int take = Math.min(n, s.getCount());
                s.shrink(take);
                n -= take;
            }
        }
    }

    /** Inserta lo que quepa y devuelve cuánto entró. */
    private int store(ItemStack in) {
        int start = in.getCount();
        for (ItemStack s : inv) {
            if (!in.isEmpty() && !s.isEmpty() && ItemStack.areItemsEqual(s, in) && ItemStack.areItemStackTagsEqual(s, in)) {
                int move = Math.min(in.getCount(), s.getMaxStackSize() - s.getCount());
                s.grow(move);
                in.shrink(move);
            }
        }
        for (int i = 0; i < inv.size() && !in.isEmpty(); i++)
            if (inv.get(i).isEmpty()) inv.set(i, in.splitStack(in.getMaxStackSize()));
        return start - in.getCount();
    }

    private void craft() {
        for (ItemStack s : inv) {
            Item i = s.getItem();
            if (!s.isEmpty() && (i == Item.getItemFromBlock(Blocks.LOG) || i == Item.getItemFromBlock(Blocks.LOG2))
                    && count(Item.getItemFromBlock(Blocks.PLANKS)) < 16) {
                int meta = i == Item.getItemFromBlock(Blocks.LOG2) ? s.getMetadata() + 4 : s.getMetadata();
                s.shrink(1);
                store(new ItemStack(Blocks.PLANKS, 4, meta));
                return;
            }
        }
        Item planks = Item.getItemFromBlock(Blocks.PLANKS), cobble = Item.getItemFromBlock(Blocks.COBBLESTONE);
        boolean stonePick = count(Items.STONE_PICKAXE) > 0;
        if (!has(ItemPickaxe.class) && count(planks) >= 5) make(planks, 5, Items.WOODEN_PICKAXE);
        else if (!has(ItemSword.class) && count(planks) >= 3) make(planks, 3, Items.WOODEN_SWORD);
        else if (!stonePick && count(cobble) >= 3 && count(planks) >= 2) {
            consume(planks, 2);
            make(cobble, 3, Items.STONE_PICKAXE);
        } else if (count(Items.STONE_SWORD) == 0 && count(cobble) >= 2 && count(planks) >= 1) {
            consume(planks, 1);
            make(cobble, 2, Items.STONE_SWORD);
        }
    }

    private void make(Item material, int n, Item result) {
        consume(material, n);
        store(new ItemStack(result));
        swingArm(EnumHand.MAIN_HAND);
    }

    private boolean collectItems() {
        List<EntityItem> items = world.getEntitiesWithinAABB(EntityItem.class, getEntityBoundingBox().grow(8, 3, 8),
                e -> !e.cannotPickup() && canEntityBeSeen(e) && hasRoom(e.getItem()));
        if (items.isEmpty()) return false;
        EntityItem item = items.get(0);
        if (getDistance(item) > 1.5) {
            if (ticksExisted % 10 == 0) getNavigator().tryMoveToEntityLiving(item, 1.0);
            return !getNavigator().noPath();
        }
        ItemStack stack = item.getItem();
        int taken = store(stack);
        onItemPickup(item, taken);
        if (stack.isEmpty()) item.setDead();
        return false;
    }

    private boolean hasRoom(ItemStack in) {
        for (ItemStack s : inv)
            if (s.isEmpty() || (ItemStack.areItemsEqual(s, in) && s.getCount() < s.getMaxStackSize())) return true;
        return false;
    }

    private void equipBest() {
        if (digging == null && build.isEmpty()) selectTool(ItemSword.class);
        for (int i = 0; i < inv.size(); i++) {
            ItemStack s = inv.get(i);
            if (!(s.getItem() instanceof ItemArmor)) continue;
            ItemArmor a = (ItemArmor) s.getItem();
            ItemStack worn = getItemStackFromSlot(a.armorType);
            if (worn.isEmpty() || ((ItemArmor) worn.getItem()).damageReduceAmount < a.damageReduceAmount) {
                setItemStackToSlot(a.armorType, s);
                inv.set(i, worn);
            }
        }
    }

    /** La mano apunta al mismo objeto del inventario (no lo duplica). */
    private void selectTool(Class<? extends Item> type) {
        ItemStack chosen = ItemStack.EMPTY;
        for (ItemStack s : inv) {
            if (s.isEmpty() || !type.isInstance(s.getItem())) continue;
            if (chosen.isEmpty() || s.getMaxDamage() > chosen.getMaxDamage()) chosen = s;
        }
        if (getHeldItemMainhand() != chosen) setItemStackToSlot(EntityEquipmentSlot.MAINHAND, chosen);
    }

    // --- Comida ---
    private int findFood() {
        for (int i = 0; i < inv.size(); i++)
            if (!inv.get(i).isEmpty() && inv.get(i).getItem() instanceof ItemFood) return i;
        return -1;
    }

    private void startEating() {
        stopWork();
        setItemStackToSlot(EntityEquipmentSlot.MAINHAND, inv.get(findFood()));
        eating = 32;
    }

    private void finishEating() {
        activity = "comiendo";
        ItemStack s = getHeldItemMainhand();
        if (!(s.getItem() instanceof ItemFood)) { eating = 0; return; }
        if (eating % 4 == 0) playSound(SoundEvents.ENTITY_GENERIC_EAT, 0.8F, 0.9F + rand.nextFloat() * 0.2F);
        if (--eating == 0) {
            heal(((ItemFood) s.getItem()).getHealAmount(s));
            playSound(SoundEvents.ENTITY_PLAYER_BURP, 0.5F, 1F);
            s.shrink(1);
            setItemStackToSlot(EntityEquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
    }

    // --- Vida, muerte y guardado ---
    @Override
    public void onLivingUpdate() {
        updateArmSwingProgress();
        super.onLivingUpdate();
        if (!world.isRemote && ticksExisted % 100 == 0) {
            heal(1F);
            if (playerHits > 0) playerHits--;
        }
    }

    @Override
    public void onDeath(DamageSource cause) {
        if (!world.isRemote && !dead) {
            stopWork();
            world.getMinecraftServer().getPlayerList().sendMessage(getCombatTracker().getDeathMessage());
            if (!world.getGameRules().getBoolean("keepInventory")) {
                for (ItemStack s : inv) if (!s.isEmpty()) entityDropItem(s.copy(), 0.5F);
                for (ItemStack s : getArmorInventoryList()) if (!s.isEmpty()) entityDropItem(s.copy(), 0.5F);
                inv.clear();
            }
            BotManager.onDeath(this);
        }
        super.onDeath(cause);
    }

    public NBTTagCompound writeInventory(NBTTagCompound tag) {
        NBTTagCompound t = new NBTTagCompound();
        ItemStackHelper.saveAllItems(t, inv);
        tag.setTag("BotInv", t);
        return tag;
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound tag) {
        super.writeEntityToNBT(tag);
        writeInventory(tag);
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound tag) {
        super.readEntityFromNBT(tag);
        ItemStackHelper.loadAllItems(tag.getCompoundTag("BotInv"), inv);
    }

    // El BotManager guarda los bots; así el chunk no crea duplicados.
    @Override
    public boolean writeToNBTOptional(NBTTagCompound tag) { return false; }
    @Override
    public boolean writeToNBTAtomically(NBTTagCompound tag) { return false; }
    @Override
    public void setPortal(BlockPos pos) { }
    @Override
    protected boolean canDespawn() { return false; }
    @Override
    public SoundCategory getSoundCategory() { return SoundCategory.PLAYERS; }
    @Override
    protected SoundEvent getHurtSound(DamageSource s) { return SoundEvents.ENTITY_PLAYER_HURT; }
    @Override
    protected SoundEvent getDeathSound() { return SoundEvents.ENTITY_PLAYER_DEATH; }
}
