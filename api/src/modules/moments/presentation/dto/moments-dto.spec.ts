import { BadRequestException, ValidationPipe } from "@nestjs/common";
import { CreateCommentDto } from "./create-comment.dto.js";
import { CreateMomentDto } from "./create-moment.dto.js";
import { ListMomentsQueryDto } from "./list-moments-query.dto.js";
import { UpdateMomentDto } from "./update-moment.dto.js";

const pipe = new ValidationPipe({ whitelist: true, transform: true });
const uuid = "0b6f1c3e-7d2a-4f5b-9c8d-1e2f3a4b5c6d";

describe("Moments & Comments DTO validation", () => {
  it("validates CreateMomentDto and strips forged authorId", async () => {
    const result = await pipe.transform(
      {
        requestId: uuid,
        caption: "Da Lat",
        mediaIds: [uuid],
        placeName: "Ho Xuan Huong",
        lat: 11.94,
        lon: 108.45,
        momentAt: "2026-12-02T08:00:00.000Z",
        authorId: uuid,
      },
      { type: "body", metatype: CreateMomentDto }
    );

    expect(result).not.toHaveProperty("authorId");
    expect(result.requestId).toBe(uuid);
  });

  it("rejects CreateMomentDto with invalid requestId or out-of-range lat", async () => {
    await expect(
      pipe.transform(
        { requestId: "not-a-uuid", caption: "Hi" },
        { type: "body", metatype: CreateMomentDto }
      )
    ).rejects.toBeInstanceOf(BadRequestException);

    await expect(
      pipe.transform(
        { requestId: uuid, caption: "Hi", lat: 95, lon: 10 },
        { type: "body", metatype: CreateMomentDto }
      )
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it("allows nullable fields in UpdateMomentDto", async () => {
    await expect(
      pipe.transform(
        { caption: null, placeName: null, lat: null, lon: null },
        { type: "body", metatype: UpdateMomentDto }
      )
    ).resolves.toEqual({
      caption: null,
      placeName: null,
      lat: null,
      lon: null,
    });
  });

  it("validates ListMomentsQueryDto limit bounds", async () => {
    await expect(
      pipe.transform(
        { cursor: "abc", limit: "25" },
        { type: "query", metatype: ListMomentsQueryDto }
      )
    ).resolves.toEqual({ cursor: "abc", limit: 25 });

    await expect(
      pipe.transform(
        { limit: "101" },
        { type: "query", metatype: ListMomentsQueryDto }
      )
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it("validates CreateCommentDto", async () => {
    await expect(
      pipe.transform(
        { body: "Nice!" },
        { type: "body", metatype: CreateCommentDto }
      )
    ).resolves.toEqual({ body: "Nice!" });

    await expect(
      pipe.transform({ body: "" }, { type: "body", metatype: CreateCommentDto })
    ).rejects.toBeInstanceOf(BadRequestException);
  });
});
