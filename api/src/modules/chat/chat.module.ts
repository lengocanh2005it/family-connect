import { Module } from "@nestjs/common";
import { ChatController } from "./presentation/chat.controller.js";

/** Chat composition root. Contract only for now (W1-B4); use cases come in W1-B5. */
@Module({ controllers: [ChatController] })
export class ChatModule {}
