package com.fakeplayers;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.storage.WorldSavedData;

public class BotData extends WorldSavedData {
    public NBTTagList bots = new NBTTagList();

    public BotData(String name) { super(name); }

    @Override
    public void readFromNBT(NBTTagCompound nbt) { bots = nbt.getTagList("bots", 10); }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        nbt.setTag("bots", bots);
        return nbt;
    }
}
