import { Controller, Get, Header, VERSION_NEUTRAL } from "@nestjs/common";
import {
  ApiExcludeEndpoint,
  ApiOkResponse,
  ApiOperation,
  ApiProduces,
  ApiTags,
} from "@nestjs/swagger";
import { SkipMinimumAppVersion } from "../../../presentation/min-app-version.guard.js";
import { assetLinks, type AssetLinkStatement } from "./asset-links.js";
import { JOIN_PAGE_CSP, downloadUrl, renderJoinPage } from "./join-page.js";

/**
 * The only public routes besides /health (W3-N6): no auth, no /v1 prefix and no app version
 * check, because a browser or Android's link verifier calls them, not the app.
 */
@ApiTags("invite-link")
@Controller({ version: VERSION_NEUTRAL })
export class InviteLinkController {
  private readonly page = renderJoinPage(
    downloadUrl(process.env.APP_DOWNLOAD_URL)
  );
  private readonly links = assetLinks(process.env);

  @Get("join")
  @SkipMinimumAppVersion
  @Header("Content-Type", "text/html; charset=utf-8")
  @Header("Content-Security-Policy", JOIN_PAGE_CSP)
  @Header("Referrer-Policy", "no-referrer")
  @Header("X-Content-Type-Options", "nosniff")
  @Header("X-Frame-Options", "DENY")
  @Header("Cache-Control", "public, max-age=300")
  @ApiOperation({
    summary: "Invite link landing page",
    description:
      "Static page for https://<host>/join#<code>. The code is in the URL fragment, so it never reaches the server; the page's script reads it in the browser and makes no request.",
  })
  @ApiProduces("text/html")
  @ApiOkResponse({ description: "The landing page." })
  join(): string {
    return this.page;
  }

  @Get(".well-known/assetlinks.json")
  @SkipMinimumAppVersion
  @Header("Content-Type", "application/json")
  @ApiExcludeEndpoint()
  assetLinks(): AssetLinkStatement[] {
    return this.links;
  }
}
