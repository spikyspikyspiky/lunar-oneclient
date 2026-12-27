package lunarviewer.mixin;

import java.lang.reflect.Field;
import net.minecraft.client.gui.screen.game.ChatScreen;
import org.lwjgl.input.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cmd + left-click on a chat message copies it, through Chatting's own copy ("Chat Visuals" in OneClient's menu): the
 * click is handed to Chatting as the right click its "Right Click to Copy Chat Message" option copies on, with its
 * shortcut held. That option has to be on. Without Chatting, or if its fields change, the click goes through as normal.
 * Not a Lunar feature, so it doesn't follow the mod's switch.
 */
@Mixin(ChatScreen.class)
abstract class ChatScreenCopyMixin {
  @Unique private static Field lunarviewer$right, lunarviewer$left, lunarviewer$shortcut;
  @Unique private static boolean lunarviewer$looked;

  @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
  private void lunarviewer$commandClickCopy(int mouseX, int mouseY, int button, CallbackInfo ci) {
    if (button != 0 || !(Keyboard.isKeyDown(Keyboard.KEY_LMETA) || Keyboard.isKeyDown(Keyboard.KEY_RMETA))) return;
    if (!lunarviewer$looked) {
      lunarviewer$looked = true;
      lunarviewer$right = lunarviewer$field("chatting$rightClicked");
      lunarviewer$left = lunarviewer$field("chatting$leftClicked");
      lunarviewer$shortcut = lunarviewer$field("chatting$shortcutHeld");
    }
    if (lunarviewer$right == null || lunarviewer$left == null || lunarviewer$shortcut == null) return;
    try {
      lunarviewer$right.setBoolean(this, true);
      lunarviewer$left.setBoolean(this, false);
      lunarviewer$shortcut.setBoolean(this, true);
      ci.cancel(); // a copy, not a click on the message's link or command
    } catch (IllegalAccessException e) {
      // leave the click as it was
    }
  }

  @Unique
  private static Field lunarviewer$field(String name) {
    try {
      Field f = ChatScreen.class.getDeclaredField(name);
      f.setAccessible(true);
      return f.getType() == boolean.class ? f : null;
    } catch (ReflectiveOperationException | RuntimeException e) {
      return null;
    }
  }
}
