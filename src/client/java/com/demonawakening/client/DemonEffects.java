package com.demonawakening.client;

import com.demonawakening.DemonAwakening;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.Random;
import java.util.UUID;

/** เอฟเฟกต์ภาพ: ออร่าจางๆ, วงเวทที่พื้น, ดวงตาเหนือหัว, วงเวทจุดวาป, วงเวทใหญ่ตามตัว */
public final class DemonEffects {
	private DemonEffects() {}

	private static final Random RNG = new Random();
	private static final DustParticleEffect WISP  = new DustParticleEffect(new Vector3f(1.00f, 0.35f, 0.25f), 0.35f);
	private static final DustParticleEffect STREAK = new DustParticleEffect(new Vector3f(0.75f, 0.05f, 0.05f), 0.4f);

	private static final Identifier EYE_SMALL = new Identifier(DemonAwakening.MOD_ID, "textures/gui/eye_small.png");
	private static final Identifier CIRCLE    = new Identifier(DemonAwakening.MOD_ID, "textures/gui/magic_circle.png");

	/** ออร่าแบบจางๆ ไม่รก: แสงแดงเรื่อรอบตัว + เส้นวนบางๆ + ประกายไฟเล็กๆ + เปลวบางๆ ลอยขึ้น */
	public static void aura(ClientWorld w, PlayerEntity p, int t) {
		double px = p.getX(), py = p.getY(), pz = p.getZ();

		// แสงแดงเรื่อๆ รอบตัว (โปร่งแสง)
		for (int k = 0; k < 2; k++) {
			double a = RNG.nextDouble() * Math.PI * 2, r = 0.35 + RNG.nextDouble() * 0.4;
			w.addParticle(ParticleTypes.AMBIENT_ENTITY_EFFECT, px + Math.cos(a) * r, py + RNG.nextDouble() * p.getHeight(), pz + Math.sin(a) * r, 0.9, 0.08, 0.08);
		}

		// เส้นวนบางๆ 2 เส้นเลื้อยขึ้นรอบตัว (เหมือนเส้นบางๆ ในรูป)
		for (int s = 0; s < 2; s++) {
			double ang = t * 0.15 + s * Math.PI;
			double y = ((t * 0.025 + s * 0.5) % 1.0) * (p.getHeight() + 0.3);
			double r = 0.8 + 0.15 * Math.sin(t * 0.1 + s);
			w.addParticle(WISP, px + Math.cos(ang) * r, py + y, pz + Math.sin(ang) * r, 0, 0, 0);
		}

		// ประกายไฟเล็กๆ ลอยขึ้นเป็นครั้งคราว
		if (t % 3 == 0) {
			double a = RNG.nextDouble() * Math.PI * 2, r = 0.4 + RNG.nextDouble() * 0.9;
			w.addParticle(ParticleTypes.FLAME, px + Math.cos(a) * r, py + RNG.nextDouble() * 1.8, pz + Math.sin(a) * r, 0, 0.025, 0);
		}

		// เปลวบางๆ พุ่งขึ้นสั้นๆ นานๆ ครั้ง
		if (t % 6 == 0) {
			double a = RNG.nextDouble() * Math.PI * 2, r = 0.5 + RNG.nextDouble() * 0.7;
			double bx = px + Math.cos(a) * r, bz = pz + Math.sin(a) * r;
			for (int i = 0; i < 6; i++)
				w.addParticle(STREAK, bx + (RNG.nextDouble() - 0.5) * 0.05, py + 0.1 + i * 0.2, bz + (RNG.nextDouble() - 0.5) * 0.05, 0, 0, 0);
		}
	}

	/** วาดวงเวท + ดวงตา + วงเวทจุดวาป + วงเวทใหญ่ตามตัว */
	public static void renderEyes(WorldRenderContext ctx) {
		ClientWorld world = ctx.world();
		if (world == null || ctx.consumers() == null) return;
		if (DemonAwakeningClient.ACTIVE.isEmpty() && DemonAwakeningClient.MARKS.isEmpty() && DemonAwakeningClient.BIG.isEmpty()) return;
		MinecraftClient mc = MinecraftClient.getInstance();
		Camera cam = ctx.camera();
		Vec3d cp = cam.getPos();
		float td = ctx.tickDelta();
		MatrixStack m = ctx.matrixStack();

		// ---------- วงเวทที่พื้น + ดวงตาเหนือหัว ----------
		for (UUID id : DemonAwakeningClient.ACTIVE) {
			PlayerEntity p = world.getPlayerByUuid(id);
			if (p == null) continue;
			float time = p.age + td;
			Vec3d feet = p.getLerpedPos(td);

			float size = 1.9f * (1f + 0.04f * (float) Math.sin(time * 0.15));
			m.push();
			m.translate(feet.x - cp.x, feet.y + 0.03 - cp.y, feet.z - cp.z);
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(time * 1.2f));
			VertexConsumer cvc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(CIRCLE));
			MatrixStack.Entry ce = m.peek();
			Matrix4f cpm = ce.getPositionMatrix();
			Matrix3f cnm = ce.getNormalMatrix();
			vtx(cvc, cpm, cnm, -size, 0, -size, 0f, 0f, 255);
			vtx(cvc, cpm, cnm, -size, 0,  size, 0f, 1f, 255);
			vtx(cvc, cpm, cnm,  size, 0,  size, 1f, 1f, 255);
			vtx(cvc, cpm, cnm,  size, 0, -size, 1f, 0f, 255);
			m.pop();

			if (p == mc.player && !cam.isThirdPerson()) continue;
			Vec3d pos = feet.add(0, p.getHeight() + 0.8 + 0.08 * Math.sin(time * 0.15), 0);
			float half = 0.45f * (1f + 0.08f * (float) Math.sin(time * 0.3));
			billboard(ctx, cam, pos.subtract(cp), EYE_SMALL, half, 255);
		}

		// ---------- วงเวทใหญ่ที่จุดวาป (มาก่อน ค้างไว้จนวาป) ----------
		for (DemonAwakeningClient.Mark mk : DemonAwakeningClient.MARKS) {
			float t = mk.age + td;
			float grow = Math.min(1f, t / 8f);
			float fadeStart = mk.life - 20f;
			float fade = t > fadeStart ? Math.max(0f, 1f - (t - fadeStart) / 20f) : 1f;
			if (fade <= 0f) continue;
			float size = 3.4f * (0.4f + 0.6f * grow) * (1f + 0.03f * (float) Math.sin(t * 0.3f));
			m.push();
			m.translate(mk.pos.x - cp.x, mk.pos.y + 0.04 - cp.y, mk.pos.z - cp.z);
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(t * 2.5f));
			VertexConsumer mvc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(CIRCLE));
			MatrixStack.Entry me = m.peek();
			int al = (int) (255 * fade);
			vtx(mvc, me.getPositionMatrix(), me.getNormalMatrix(), -size, 0, -size, 0f, 0f, al);
			vtx(mvc, me.getPositionMatrix(), me.getNormalMatrix(), -size, 0,  size, 0f, 1f, al);
			vtx(mvc, me.getPositionMatrix(), me.getNormalMatrix(),  size, 0,  size, 1f, 1f, al);
			vtx(mvc, me.getPositionMatrix(), me.getNormalMatrix(),  size, 0, -size, 1f, 0f, al);
			m.pop();
		}

		// ---------- วงเวทขนาดใหญ่ตามตัวผู้เล่น (สกิลดาเมจ) ----------
		for (UUID id : DemonAwakeningClient.BIG) {
			PlayerEntity p = world.getPlayerByUuid(id);
			if (p == null) continue;
			float time = p.age + td;
			Vec3d feet = p.getLerpedPos(td);
			float size = (float) DemonAwakening.CIRCLE_RADIUS * 1.08f * (1f + 0.02f * (float) Math.sin(time * 0.1f));
			m.push();
			m.translate(feet.x - cp.x, feet.y + 0.02 - cp.y, feet.z - cp.z);
			m.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(time * 0.8f));
			VertexConsumer bvc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(CIRCLE));
			MatrixStack.Entry be = m.peek();
			vtx(bvc, be.getPositionMatrix(), be.getNormalMatrix(), -size, 0, -size, 0f, 0f, 235);
			vtx(bvc, be.getPositionMatrix(), be.getNormalMatrix(), -size, 0,  size, 0f, 1f, 235);
			vtx(bvc, be.getPositionMatrix(), be.getNormalMatrix(),  size, 0,  size, 1f, 1f, 235);
			vtx(bvc, be.getPositionMatrix(), be.getNormalMatrix(),  size, 0, -size, 1f, 0f, 235);
			m.pop();
		}
	}

	/** สี่เหลี่ยมหันเข้าหากล้องเสมอ ตำแหน่ง rel = ตำแหน่งสัมพัทธ์กับกล้อง */
	private static void billboard(WorldRenderContext ctx, Camera cam, Vec3d rel, Identifier tex, float half, int alpha) {
		MatrixStack m = ctx.matrixStack();
		m.push();
		m.translate(rel.x, rel.y, rel.z);
		m.multiply(cam.getRotation());
		VertexConsumer vc = ctx.consumers().getBuffer(RenderLayer.getEntityTranslucentEmissive(tex));
		MatrixStack.Entry e = m.peek();
		Matrix4f pm = e.getPositionMatrix(); Matrix3f nm = e.getNormalMatrix();
		vtx(vc, pm, nm, -half, -half, 0f, 1f, 1f, alpha);
		vtx(vc, pm, nm, -half,  half, 0f, 1f, 0f, alpha);
		vtx(vc, pm, nm,  half,  half, 0f, 0f, 0f, alpha);
		vtx(vc, pm, nm,  half, -half, 0f, 0f, 1f, alpha);
		m.pop();
	}

	private static void vtx(VertexConsumer vc, Matrix4f pm, Matrix3f nm, float x, float y, float z, float u, float v, int alpha) {
		vc.vertex(pm, x, y, z).color(255, 255, 255, alpha).texture(u, v)
			.overlay(OverlayTexture.DEFAULT_UV).light(0xF000F0).normal(nm, 0f, 1f, 0f).next();
	}
}
