package com.demonawakening;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.DamageUtil;
import net.minecraft.entity.attribute.EntityAttributeInstance;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.Monster;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.packet.s2c.play.EntityVelocityUpdateS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** ฝั่งเซิร์ฟเวอร์ (รวมถึง Singleplayer): ตรวจเลือด, ให้พลัง, นับการฆ่า, เปิด/ปิดพลัง */
public class DemonAwakening implements ModInitializer {
	public static final String MOD_ID = "demon_awakening";

	public static final Identifier S2C_PROMPT = new Identifier(MOD_ID, "prompt");
	public static final Identifier S2C_STATE  = new Identifier(MOD_ID, "state");
	public static final Identifier S2C_SELF   = new Identifier(MOD_ID, "self");
	public static final Identifier C2S_ANSWER = new Identifier(MOD_ID, "answer");
	public static final Identifier C2S_TOGGLE = new Identifier(MOD_ID, "toggle");
	public static final Identifier C2S_DASH   = new Identifier(MOD_ID, "dash");     // สกิลวาบ
	public static final Identifier S2C_WARP   = new Identifier(MOD_ID, "warp");     // วงเวทที่จุดวาป (ground xyz + หน่วงกี่ tick)
	public static final Identifier C2S_CIRCLE = new Identifier(MOD_ID, "circle");   // สกิลวงเวทใหญ่ตามตัว
	public static final Identifier S2C_CIRCLE = new Identifier(MOD_ID, "circlefx"); // uuid + วงเวทใหญ่เปิดอยู่หรือไม่

	// ===== ค่าปรับแต่ง =====
	public static final float  PROMPT_HEALTH = 6.0f;    // เลือด <= 3 หัวใจ จะมีคำเชิญปีศาจเด้ง
	public static final float  LOW_HEALTH = 2.0f;       // เลือด <= 1 หัวใจ (ตอนมีพลัง) จะไม่ตาย
	public static final int    KILL_GOAL = 66;          // ครบแล้ว: ฆ่าแล้วเลือดเด้งเต็ม + ปลดล็อกปุ่มเปิด/ปิดพลัง
	public static final double SPEED_BONUS = 0.6;       // +60% ความเร็ว
	public static final double ATTACK_BONUS = 10.0;     // +10 ดาเมจ (5 หัวใจ)
	public static final double KNOCKBACK_RESIST = 0.6;  // ความอึด: ต้านแรงสะท้อน
	// สกิลวาป (ปุ่ม G): วงเวทมาก่อน แล้วอีก WARP_DELAY tick ค่อยวาป
	public static final double WARP_RANGE = 16.0;       // ระยะวาปไกลสุด (บล็อก) ถ้าชนกำแพงจะหยุดก่อน
	public static final int    WARP_DELAY = 100;        // หน่วง 5 วินาที
	public static final int    WARP_COOLDOWN = 100;     // คูลดาวน์ 5 วินาที (เริ่มนับหลังวาปเสร็จ)
	// สกิลวงเวทใหญ่ (ปุ่ม H): วงเวทตามตัว ทำดาเมจมอนสเตอร์ในวง
	public static final double CIRCLE_RADIUS = 5.0;     // รัศมีวง (บล็อก)
	public static final float  CIRCLE_DAMAGE = 50f;     // ดาเมจต่อมอนสเตอร์ต่อครั้ง
	public static final int    CIRCLE_TICK = 20;        // ทำดาเมจทุก 1 วินาที
	public static final int    CIRCLE_DURATION = 600;   // อยู่ 30 วินาที
	public static final int    CIRCLE_COOLDOWN = 300;   // คูลดาวน์ 15 วินาที (เริ่มนับตอนใช้)
	public static final int    RESISTANCE_LEVEL = 2;    // ความอึด: Resistance III (ลดดาเมจ 60%) ใส่ -1 เพื่อปิด

	private static final UUID SPEED_ID  = UUID.fromString("5b0d6e0e-1c0a-4d3a-9f6e-d3a10e000001");
	private static final UUID ATTACK_ID = UUID.fromString("5b0d6e0e-1c0a-4d3a-9f6e-d3a10e000002");
	private static final UUID KB_ID     = UUID.fromString("5b0d6e0e-1c0a-4d3a-9f6e-d3a10e000003");

	private static class St {
		boolean accepted;      // ยอมรับสัญญาแล้ว (อยู่จนกว่าจะตาย)
		boolean enabled = true; // สวิตช์เปิด/ปิดพลัง (ใช้ได้เมื่อฆ่าครบ 66)
		boolean active;        // พลังกำลังทำงานจริง = accepted && enabled
		boolean armed = true;  // พร้อมเด้งหน้าต่าง (รีเซ็ตเมื่อเลือด > 3 หัวใจ)
		boolean waiting;
		int kills;
		int warpTicks, warpCd, circleTicks, circleCd;
		Vec3d warpTarget;
		World warpWorld;
	}
	private static final Map<UUID, St> STATES = new HashMap<>();
	private static St st(ServerPlayerEntity p) { return STATES.computeIfAbsent(p.getUuid(), k -> new St()); }

	@Override
	public void onInitialize() {
		ServerPlayNetworking.registerGlobalReceiver(C2S_ANSWER, (server, player, handler, buf, sender) -> {
			boolean yes = buf.readBoolean();
			server.execute(() -> {
				St s = st(player);
				if (!s.waiting) return;
				s.waiting = false;
				if (yes && player.isAlive()) {
					s.accepted = true;
					s.enabled = true;
					s.kills = 0;
					player.setHealth(player.getMaxHealth());      // เลือดเด้งเต็มทันที
					player.getHungerManager().setFoodLevel(20);
					setActive(player, s, true);
				}
			});
		});

		ServerPlayNetworking.registerGlobalReceiver(C2S_TOGGLE, (server, player, handler, buf, sender) -> {
			boolean on = buf.readBoolean();
			server.execute(() -> {
				St s = st(player);
				if (!s.accepted || s.kills < KILL_GOAL || !player.isAlive()) return;   // ต้องยอมรับ + ฆ่าครบ 66 แล้วเท่านั้น
				s.enabled = on;
				setActive(player, s, on);
			});
		});

		ServerPlayNetworking.registerGlobalReceiver(C2S_DASH, (server, player, handler, buf, sender) -> server.execute(() -> {
			St s = st(player);
			if (!s.active || s.warpCd > 0 || s.warpTicks > 0 || !player.isAlive()) return;   // ต้องมีพลังเปิดอยู่
			World world = player.getWorld();
			Vec3d eye = player.getEyePos();
			Vec3d dir = player.getRotationVec(1f).normalize();

			// ไกลสุด WARP_RANGE หรือหยุดก่อนชนบล็อก
			BlockHitResult hit = world.raycast(new RaycastContext(eye, eye.add(dir.multiply(WARP_RANGE)),
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, player));
			double maxDist = WARP_RANGE;
			if (hit.getType() != HitResult.Type.MISS) maxDist = Math.max(0.0, hit.getPos().distanceTo(eye) - 0.6);

			// หาจุดที่ยืนได้โดยไม่ฝังบล็อก: ถอยทีละ 0.5 บล็อก และลองยกขึ้นถ้าติดพื้น
			Vec3d from = player.getPos();
			Vec3d target = null;
			for (double d = maxDist; d >= 0.5 && target == null; d -= 0.5) {
				for (double up = 0.0; up <= 1.0; up += 0.5) {
					Vec3d delta = dir.multiply(d).add(0, up, 0);
					if (world.isSpaceEmpty(player, player.getBoundingBox().offset(delta))) { target = from.add(delta); break; }
				}
			}
			if (target == null) return;   // ไม่มีที่ว่างให้วาป

			BlockHitResult down = world.raycast(new RaycastContext(target.add(0, 0.5, 0), target.add(0, -24, 0),
				RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, player));
			Vec3d ground = down.getType() != HitResult.Type.MISS ? down.getPos() : target;

			s.warpTarget = target; s.warpWorld = world; s.warpTicks = WARP_DELAY;
			PacketByteBuf b = PacketByteBufs.create();
			b.writeDouble(ground.x); b.writeDouble(ground.y); b.writeDouble(ground.z);
			b.writeInt(WARP_DELAY);
			for (ServerPlayerEntity o : server.getPlayerManager().getPlayerList()) ServerPlayNetworking.send(o, S2C_WARP, b);
		}));

		ServerPlayNetworking.registerGlobalReceiver(C2S_CIRCLE, (server, player, handler, buf, sender) -> server.execute(() -> {
			St s = st(player);
			if (!s.active || s.circleCd > 0 || !player.isAlive()) return;
			boolean was = s.circleTicks > 0;
			s.circleCd = CIRCLE_COOLDOWN;
			s.circleTicks = CIRCLE_DURATION;
			if (!was) broadcastCircle(player, true);
		}));

		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
			if (!(entity instanceof ServerPlayerEntity p)) return true;
			St s = STATES.get(p.getUuid());
			if (s == null) return true;
			if (source.isIn(DamageTypeTags.BYPASSES_INVULNERABILITY)) return true;   // ตกโลกว่างเปล่า / คำสั่ง /kill

			// 1) มีพลังอยู่และเลือด <= 1 หัวใจ หรือกำลังเลือกคำเชิญอยู่ = ไม่โดนดาเมจ
			if ((s.active && p.getHealth() <= LOW_HEALTH) || s.waiting) return false;

			// 2) ยังไม่ยอมรับ แต่โดนโจมตีครั้งเดียวแล้วจะตาย (ไม่ว่าจากอะไร) → รอดที่ 1 HP แล้วปีศาจเสนอพลัง
			if (!s.accepted && s.armed) {
				float dmg = amount;
				if (!source.isIn(DamageTypeTags.BYPASSES_ARMOR))
					dmg = DamageUtil.getDamageLeft(dmg, (float) p.getArmor(), (float) p.getAttributeValue(EntityAttributes.GENERIC_ARMOR_TOUGHNESS));
				if (p.getHealth() + p.getAbsorptionAmount() - dmg <= 0f) {
					p.setHealth(1.0f);
					offer(p, s);
					return false;
				}
			}
			return true;
		});

		ServerTickEvents.END_SERVER_TICK.register(this::tick);

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayerEntity p) { resetPlayer(p); return; }
			if (!(entity instanceof Monster)) return;
			if (!(source.getAttacker() instanceof ServerPlayerEntity killer)) return;
			St s = st(killer);
			if (!s.accepted || !s.active) return;
			s.kills++;
			if (s.kills >= KILL_GOAL) {                       // ครบ 66: ฆ่าแล้วเลือดเด้งเต็ม
				killer.setHealth(killer.getMaxHealth());
				((ServerWorld) killer.getWorld()).spawnParticles(ParticleTypes.HEART,
					killer.getX(), killer.getY() + 1.0, killer.getZ(), 8, 0.4, 0.5, 0.4, 0.02);
			}
			sendSelf(killer, s, true);
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			for (ServerPlayerEntity o : server.getPlayerManager().getPlayerList()) {
				St s = STATES.get(o.getUuid());
				if (s != null && s.active) sendState(handler.player, o.getUuid(), true);
				if (s != null && s.circleTicks > 0) sendCircle(handler.player, o.getUuid(), true);
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			resetPlayer(handler.player);
			STATES.remove(handler.player.getUuid());
		});
	}

	private static void offer(ServerPlayerEntity p, St s) {
		s.armed = false;
		s.waiting = true;
		ServerPlayNetworking.send(p, S2C_PROMPT, PacketByteBufs.create());
	}

	private void tick(MinecraftServer server) {
		for (ServerPlayerEntity p : server.getPlayerManager().getPlayerList()) {
			St s = st(p);
			if (!p.isAlive()) continue;

			if (s.accepted) {
				if (s.enabled != s.active) setActive(p, s, s.enabled);
				if (s.active && RESISTANCE_LEVEL >= 0 && server.getTicks() % 20 == 0)       // ความอึด
					p.addStatusEffect(new StatusEffectInstance(StatusEffects.RESISTANCE, 60, RESISTANCE_LEVEL, false, false, false));
				if (s.active) skillTick(p, s);
				continue;
			}

			boolean low = p.getHealth() <= PROMPT_HEALTH;
			if (!low) s.armed = true;
			else if (s.armed && !s.waiting) offer(p, s);
		}
	}

	private void skillTick(ServerPlayerEntity p, St s) {
		if (s.warpCd > 0) s.warpCd--;
		if (s.circleCd > 0) s.circleCd--;

		if (s.warpTicks > 0 && --s.warpTicks == 0) doWarp(p, s);

		if (s.circleTicks > 0) {
			s.circleTicks--;
			if (s.circleTicks % CIRCLE_TICK == 0) damageAround(p);
			if (s.circleTicks == 0) broadcastCircle(p, false);
		}
	}

	/** ครบเวลาหน่วง → วาปไปยังจุดที่วงเวทบอกไว้ */
	private void doWarp(ServerPlayerEntity p, St s) {
		Vec3d t = s.warpTarget;
		s.warpTarget = null;
		if (t == null || p.getWorld() != s.warpWorld) return;
		if (!p.getWorld().isSpaceEmpty(p, p.getBoundingBox().offset(t.subtract(p.getPos())))) return;   // จุดหมายถูกบล็อกไปแล้ว
		p.networkHandler.requestTeleport(t.x, t.y, t.z, p.getYaw(), p.getPitch());
		p.setVelocity(Vec3d.ZERO);
		p.fallDistance = 0;
		s.warpCd = WARP_COOLDOWN;
	}

	/** ทำดาเมจมอนสเตอร์ทุกตัวในวงเวท (นับเป็นการฆ่าของผู้เล่น) */
	private void damageAround(ServerPlayerEntity p) {
		ServerWorld w = (ServerWorld) p.getWorld();
		Box box = p.getBoundingBox().expand(CIRCLE_RADIUS, 2.0, CIRCLE_RADIUS);
		double r2 = CIRCLE_RADIUS * CIRCLE_RADIUS;
		for (MobEntity m : w.getEntitiesByClass(MobEntity.class, box, e -> e instanceof Monster && e.isAlive() && e.squaredDistanceTo(p) <= r2))
			m.damage(p.getDamageSources().playerAttack(p), CIRCLE_DAMAGE);
	}

	private void cancelSkills(ServerPlayerEntity p, St s) {
		s.warpTicks = 0; s.warpTarget = null;
		if (s.circleTicks > 0) { s.circleTicks = 0; broadcastCircle(p, false); }
	}

	private static void broadcastCircle(ServerPlayerEntity p, boolean on) {
		for (ServerPlayerEntity o : p.getServer().getPlayerManager().getPlayerList()) sendCircle(o, p.getUuid(), on);
	}

	private static void sendCircle(ServerPlayerEntity to, UUID who, boolean on) {
		PacketByteBuf b = PacketByteBufs.create();
		b.writeUuid(who); b.writeBoolean(on);
		ServerPlayNetworking.send(to, S2C_CIRCLE, b);
	}

	private void setActive(ServerPlayerEntity p, St s, boolean on) {
		s.active = on;
		EntityAttributeInstance spd = p.getAttributeInstance(EntityAttributes.GENERIC_MOVEMENT_SPEED);
		EntityAttributeInstance atk = p.getAttributeInstance(EntityAttributes.GENERIC_ATTACK_DAMAGE);
		EntityAttributeInstance kb  = p.getAttributeInstance(EntityAttributes.GENERIC_KNOCKBACK_RESISTANCE);
		if (spd != null) spd.removeModifier(SPEED_ID);
		if (atk != null) atk.removeModifier(ATTACK_ID);
		if (kb != null) kb.removeModifier(KB_ID);
		if (on) {
			if (spd != null) spd.addTemporaryModifier(new EntityAttributeModifier(SPEED_ID, "demon_speed", SPEED_BONUS, EntityAttributeModifier.Operation.MULTIPLY_TOTAL));
			if (atk != null) atk.addTemporaryModifier(new EntityAttributeModifier(ATTACK_ID, "demon_attack", ATTACK_BONUS, EntityAttributeModifier.Operation.ADDITION));
			if (kb != null) kb.addTemporaryModifier(new EntityAttributeModifier(KB_ID, "demon_kb", KNOCKBACK_RESIST, EntityAttributeModifier.Operation.ADDITION));
		} else {
			p.removeStatusEffect(StatusEffects.RESISTANCE);
			cancelSkills(p, s);
		}
		for (ServerPlayerEntity o : p.getServer().getPlayerManager().getPlayerList())
			sendState(o, p.getUuid(), on);
		sendSelf(p, s, false);
	}

	private void resetPlayer(ServerPlayerEntity p) {
		St s = STATES.get(p.getUuid());
		if (s == null) return;
		if (s.active) setActive(p, s, false);
		s.accepted = false; s.enabled = true; s.waiting = false; s.armed = true; s.kills = 0;
		cancelSkills(p, s); s.warpCd = 0; s.circleCd = 0;
		sendSelf(p, s, false);
	}

	private static void sendState(ServerPlayerEntity to, UUID who, boolean active) {
		PacketByteBuf b = PacketByteBufs.create();
		b.writeUuid(who); b.writeBoolean(active);
		ServerPlayNetworking.send(to, S2C_STATE, b);
	}

	private static void sendSelf(ServerPlayerEntity p, St s, boolean killedNow) {
		PacketByteBuf b = PacketByteBufs.create();
		b.writeBoolean(s.accepted); b.writeInt(s.kills); b.writeBoolean(killedNow);
		ServerPlayNetworking.send(p, S2C_SELF, b);
	}
}
