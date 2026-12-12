package com.hibiscusmc.hmccosmetics.user.manager;

import com.hibiscusmc.hmccosmetics.HMCCosmeticsPlugin;
import com.hibiscusmc.hmccosmetics.config.Settings;
import com.hibiscusmc.hmccosmetics.cosmetic.types.CosmeticBalloonType;
import com.hibiscusmc.hmccosmetics.user.CosmeticUser;
import com.hibiscusmc.hmccosmetics.user.CosmeticUsers;
import com.hibiscusmc.hmccosmetics.util.HMCCServerUtils;
import com.hibiscusmc.hmccosmetics.util.MessagesUtil;
import com.hibiscusmc.hmccosmetics.util.packets.HMCCPacketManager;
import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.entity.data.BukkitEntityData;
import com.ticxo.modelengine.api.model.ActiveModel;
import com.ticxo.modelengine.api.model.ModeledEntity;
import lombok.Getter;
import me.lojosho.hibiscuscommons.hooks.Hooks;
import me.lojosho.hibiscuscommons.nms.NMSHandlers;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public class UserBalloonManager {

    private final CosmeticUser user;
    @Getter
    private BalloonType balloonType;
    private CosmeticBalloonType cosmeticBalloonType;
    @Getter
    private UserBalloonPufferfish pufferfish;
    private final ArmorStand modelEntity;
    /** giraffe (12-12 몸 크기): 풍선에 마지막으로 건 크기 배율 — 사람 크기가 바뀌면 다시 건다 */
    @Getter
    private double appliedScale = 1.0;

    public UserBalloonManager(CosmeticUser user, @NotNull Location location) {
        this.user = user;
        // giraffe: 줄 고정점은 손님 화면에만 있는 거치대 — 풍선 물고기와 같이 띄우고 같이 지운다 (UserBalloonPufferfish)
        this.pufferfish = new UserBalloonPufferfish(user.getUniqueId(),
                NMSHandlers.getHandler().getUtilHandler().getNextEntityId(location.getWorld()),
                NMSHandlers.getHandler().getUtilHandler().getNextEntityId(location.getWorld()),
                UUID.randomUUID());
        this.modelEntity = location.getWorld().spawn(location, ArmorStand.class, (e) -> {
            e.setInvisible(true);
            e.setGravity(false);
            e.setSilent(true);
            e.setInvulnerable(true);
            e.setSmall(true);
            e.setMarker(true);
            e.setPersistent(false);
            e.setAI(false);
            e.getPersistentDataContainer().set(HMCCServerUtils.getCosmemeticMobKey(), PersistentDataType.BOOLEAN, true);
        });
    }

    /**
     * giraffe: 줄 고정점을 사람 위에 태운 것으로 보낸다 — 손님 화면에서만 태우므로 서버의 사람은 탑승자가 없다.
     * 서버에 진짜로 태우면 사람이 탑승자를 가진 것이 되어 다른 월드로 가는 순간이동(마을 · 워프 · 스폰)이 전부 실패한다(10-23).
     * 사람의 탑승자 목록은 한 번에 통째로 바뀌므로 등 치장 거치대 · 다른 풍선 고정점까지 한 목록으로 보낸다
     */
    public void mountLeashAnchor(CosmeticUser user, List<Player> sendTo) {
        Entity owner = user.getEntity();
        if (owner == null || sendTo.isEmpty()) return;
        List<Player> others = new ArrayList<>(sendTo);
        Player self = user.getPlayer();
        if (self != null && others.remove(self)) {
            HMCCPacketManager.sendRidingPacket(owner.getEntityId(), user.getBackpackPassengerIds(true), List.of(self));
        }
        if (!others.isEmpty()) HMCCPacketManager.sendRidingPacket(owner.getEntityId(), user.getBackpackPassengerIds(false), others);
    }

    /** giraffe: 줄을 묶을 엔티티 — 손님 화면의 줄 고정점 */
    public int getLeashHolderId(Entity fallback) {
        return pufferfish.getLeashAnchorEntityId();
    }

    public void spawnModel(@NotNull CosmeticBalloonType cosmeticBalloonType, Color color) {
        // redo this
        if (cosmeticBalloonType.getModelName() != null && Hooks.isActiveHook("ModelEngine")) {
            balloonType = BalloonType.MODELENGINE;
        } else {
            if (cosmeticBalloonType.getItem() != null) {
                balloonType = BalloonType.ITEM;
            } else {
                balloonType = BalloonType.NONE;
            }
        }
        this.cosmeticBalloonType = cosmeticBalloonType;
        MessagesUtil.sendDebugMessages("balloontype is " + balloonType);

        if (balloonType == BalloonType.MODELENGINE) {
            String id = cosmeticBalloonType.getModelName();
            MessagesUtil.sendDebugMessages("Attempting Spawning for " + id);
            if (ModelEngineAPI.getBlueprint(id) == null) {
                MessagesUtil.sendDebugMessages("Invalid Model Engine Blueprint " + id, Level.SEVERE);
                return;
            }
            ModeledEntity modeledEntity = ModelEngineAPI.getOrCreateModeledEntity(modelEntity);
            ActiveModel model = ModelEngineAPI.createActiveModel(ModelEngineAPI.getBlueprint(id));
            model.setCanHurt(false);
            modeledEntity.addModel(model, false);

            if (color != null) {
                modeledEntity.getModels().forEach((d, singleModel) -> {
                    if (cosmeticBalloonType.isDyeablePart(d)) {
                        singleModel.setDefaultTint(color);
                        singleModel.getModelRenderer().sendToClient(ModelEngineAPI.getNMSHandler().createParsers());
                    }
                });
            }

            BukkitEntityData data = (BukkitEntityData) modeledEntity.getBase().getData();
            data.setBlockedCullIgnoreRadius((double) Settings.getViewDistance());
            data.getTracked().setPlayerPredicate(this::playerCheck);
            return;
        }
        if (balloonType == BalloonType.ITEM) {
            modelEntity.getEquipment().setHelmet(cosmeticBalloonType.getItem());
        }
    }

    /**
     * giraffe (12-12 몸 크기): 풍선 크기를 사람 크기 배율에 맞춘다 — 몸을 키우거나 줄이면 풍선도 같은 배율로.
     * 그림 거치대(서버 엔티티)는 크기 속성을 바꾸면 보는 사람 모두에게 자동으로 가고, 줄 끝(손님 화면에만 있는 물고기)은
     * 지금 보고 있는 사람에게 크기 패킷을 보낸다(새로 보는 사람은 띄울 때 {@link #sendScaleTo} 로 받는다). 같은 값이면 아무것도 안 한다.
     */
    public void applyScale(double scale) {
        if (Math.abs(scale - appliedScale) < 1.0E-6) return;
        appliedScale = scale;
        AttributeInstance attribute = modelEntity.getAttribute(Attribute.SCALE);
        if (attribute != null) attribute.setBaseValue(scale);
        if (balloonType == BalloonType.MODELENGINE) {
            ModeledEntity modeled = ModelEngineAPI.getModeledEntity(modelEntity);
            if (modeled != null) modeled.getModels().values().forEach(model -> model.setScale(scale));
        }
        List<Player> viewers = new ArrayList<>(pufferfish.getViewers());
        if (!viewers.isEmpty()) HMCCPacketManager.sendEntityScalePacket(getPufferfishBalloonId(), scale, viewers);   // 기본 크기로 돌아갈 때도 보낸다
    }

    /** giraffe (12-12 몸 크기): 줄 끝 물고기 크기를 보낸다 — 기본 크기면 보내지 않는다(띄울 때 기본값) */
    public void sendScaleTo(List<Player> sendTo) {
        if (sendTo.isEmpty() || Math.abs(appliedScale - 1.0) < 1.0E-6) return;
        HMCCPacketManager.sendEntityScalePacket(getPufferfishBalloonId(), appliedScale, sendTo);
    }

    public void remove() {
        // This code is like a brick road, always bumpy.
        // Basically, the balloon viewers ignore people in wardrobe, which well, if your the user in the wardrobe, ain't including you.
        // This manually passes in the viewers for it to destroy, which includes the person in the wardrobe
        if (user.getPlayer() != null && user.isInWardrobe()) pufferfish.destroyPufferfish(List.of(user.getPlayer()));
        else pufferfish.destroyPufferfish();

        if (balloonType == BalloonType.MODELENGINE) {
            final ModeledEntity entity = ModelEngineAPI.getModeledEntity(modelEntity);
            if (entity == null) {
                MessagesUtil.sendDebugMessages("Balloon Removal Failed - Model Entity is Null");
                return;
            }

            entity.destroy();
            MessagesUtil.sendDebugMessages("Balloon Model Engine Removal");
        }

        modelEntity.remove();
        cosmeticBalloonType = null;
        MessagesUtil.sendDebugMessages("Balloon Entity Removed");
    }

    public void addPlayerToModel(final CosmeticUser user, final CosmeticBalloonType cosmeticBalloonType) {
        addPlayerToModel(user, cosmeticBalloonType, null);
    }

    public void addPlayerToModel(final CosmeticUser user, final CosmeticBalloonType cosmeticBalloonType, Color color) {
        if (balloonType == BalloonType.MODELENGINE) {
            final ModeledEntity model = ModelEngineAPI.getModeledEntity(modelEntity);
            if (model == null) {
                spawnModel(cosmeticBalloonType, color);
                MessagesUtil.sendDebugMessages("model is null");
                return;
            }

            MessagesUtil.sendDebugMessages("Show to player");
            return;
        }
        if (balloonType == BalloonType.ITEM) {
            modelEntity.getEquipment().setHelmet(user.getUserCosmeticItem(cosmeticBalloonType));
        }
    }
    public void removePlayerFromModel(final Player viewer) {
        if (balloonType == BalloonType.MODELENGINE) {
            final ModeledEntity model = ModelEngineAPI.getModeledEntity(modelEntity);
            if (model == null) return;

            MessagesUtil.sendDebugMessages("Hidden from player");
            return;
        }
        if (balloonType == BalloonType.ITEM) {
            modelEntity.getEquipment().clear();
            return;
        }
    }

    public Entity getModelEntity() {
        return this.modelEntity;
    }


    public int getPufferfishBalloonId() {
        return pufferfish.getPufferFishEntityId();
    }

    public UUID getPufferfishBalloonUniqueId() {
        return pufferfish.getUuid();
    }

    public UUID getModelUnqiueId() {
        return getModelEntity().getUniqueId();
    }

    public int getModelId() {
        return getModelEntity().getEntityId();
    }

    public Location getLocation() {
        return this.getModelEntity().getLocation();
    }

    public void setLocation(Location location) {
        this.getModelEntity().teleport(location);
    }

    public Vector getVelocity() {
        return getModelEntity().getVelocity();
    }

    public void setVelocity(Vector vector) {
        this.getModelEntity().setVelocity(vector);
    }

    public void sendRemoveLeashPacket(List<Player> viewer) {
        HMCCPacketManager.sendLeashPacket(getPufferfishBalloonId(), -1, viewer);
    }

    public void sendRemoveLeashPacket() {
        HMCCPacketManager.sendLeashPacket(getPufferfishBalloonId(), -1, getLocation());
    }

    public void sendLeashPacket(int entityId) {
        if (cosmeticBalloonType.isShowLead()) {
            HMCCPacketManager.sendLeashPacket(getPufferfishBalloonId(), entityId, getLocation());
        }
    }

    public enum BalloonType {
        MODELENGINE,
        ITEM,
        NONE
    }

    private boolean playerCheck(final Player player) {
        MessagesUtil.sendDebugMessages("playerCheck");
        CosmeticUser viewer = CosmeticUsers.getUser(player.getUniqueId());

        if (user.getPlayer() == player) {
            return (!user.isHidden());
        } else {
            if (user.isInWardrobe()) return false;
            MessagesUtil.sendDebugMessages("playerCheck - Not Same Player");
            if (viewer != null && viewer.isInWardrobe()) {
                MessagesUtil.sendDebugMessages("playerCheck - Viewer in Wardrobe");
                return false;
            }
        }
        return (!user.isHidden());
    }
}
