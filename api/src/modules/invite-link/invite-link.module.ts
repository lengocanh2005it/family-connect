import { Module } from "@nestjs/common";
import { InviteLinkController } from "./presentation/invite-link.controller.js";

@Module({ controllers: [InviteLinkController] })
export class InviteLinkModule {}
