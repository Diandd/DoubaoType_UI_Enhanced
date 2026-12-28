// Render an Icon Composer master into five Android density buckets.
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

let root = URL(fileURLWithPath: CommandLine.arguments[1])
let output = root.appendingPathComponent("app/src/main")
let color = CGColorSpace(name: CGColorSpace.sRGB)!
guard let library = dlopen(CommandLine.arguments[2], RTLD_NOW | RTLD_LOCAL),
  let encodeWebP = dlsym(library, "WebPEncodeLosslessRGBA"),
  let freeWebP = dlsym(library, "WebPFree")
else {
  FileHandle.standardError.write(
    Data("Cannot load the specified libwebp and its dependencies.\n".utf8))
  exit(1)
}
typealias Encoder =
  @convention(c) (
    UnsafePointer<UInt8>, Int32, Int32, Int32, UnsafeMutablePointer<UnsafeMutablePointer<UInt8>?>
  ) -> Int
typealias Deallocator = @convention(c) (UnsafeMutableRawPointer?) -> Void
let encode = unsafeBitCast(encodeWebP, to: Encoder.self)
let release = unsafeBitCast(freeWebP, to: Deallocator.self)
func read(_ file: String) -> CGImage {
  let url = URL(fileURLWithPath: file)
  return CGImageSourceCreateImageAtIndex(CGImageSourceCreateWithURL(url as CFURL, nil)!, 0, nil)!
}
func surface(_ n: Int) -> CGContext {
  let c = CGContext(
    data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4, space: color,
    bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
  c.interpolationQuality = .high
  return c
}
func square(_ size: CGFloat) -> CGRect { CGRect(x: 0, y: 0, width: size, height: size) }
func pixels(_ c: CGContext) -> UnsafeMutablePointer<UInt8> {
  c.data!.assumingMemoryBound(to: UInt8.self)
}
func png(_ image: CGImage, _ url: URL) {
  let dest = CGImageDestinationCreateWithURL(
    url as CFURL, UTType.png.identifier as CFString, 1, nil)!
  CGImageDestinationAddImage(dest, image, nil)
  precondition(CGImageDestinationFinalize(dest))
}
func webp(_ c: CGContext, _ url: URL) throws {
  let n = Int32(c.width)
  let p = pixels(c)
  for x in stride(from: 0, to: c.width * c.height * 4, by: 4) {
    let a = Int(p[x + 3])
    if a > 0 && a < 255 {
      for j in 0..<3 { p[x + j] = UInt8(min(255, (Int(p[x + j]) * 255 + a / 2) / a)) }
    }
  }
  var raw: UnsafeMutablePointer<UInt8>?
  let size = encode(p, n, n, 4 * n, &raw)
  precondition(size > 0)
  defer { release(raw) }
  try Data(bytes: raw!, count: size).write(to: url)
}
let master = read("Master.png")
let face = read("Doubao.icon/Assets/Portrait.png")
let doc =
  try JSONSerialization.jsonObject(
    with: Data(contentsOf: URL(fileURLWithPath: "Doubao.icon/icon.json"))) as! [String: Any]
func frame(_ group: String, _ size: CGFloat) -> CGRect {
  let g = (doc["groups"] as! [[String: Any]]).first { ($0["name"] as! String) == group }!
  let p = (g["layers"] as! [[String: Any]])[0]["position"] as! [String: Any]
  let side = size * (p["scale"] as! CGFloat)
  let offset = p["translation-in-points"] as! [CGFloat]
  return CGRect(
    x: (1024 - side) / 2 + offset[0], y: (1024 - side) / 2 - offset[1], width: side, height: side)
}
// Recover a transparent foreground from the composer's full export, keeping
// the independently editable portrait and the badge inside the launcher mask.
let full = square(1024)
let matte = surface(1024)
matte.draw(face, in: frame("Doubao", 1024))
matte.setFillColor(gray: 1, alpha: 1)
matte.fillEllipse(in: frame("Rim", 342))
let details = surface(1024)
details.draw(master, in: full)
details.setBlendMode(.destinationIn)
details.draw(matte.makeImage()!, in: full)
let ink = surface(1024)
ink.setShadow(
  offset: CGSize(width: 0, height: -10), blur: 22,
  color: CGColor(srgbRed: 0.15, green: 0.27, blue: 0.5, alpha: 0.22))
ink.draw(details.makeImage()!, in: full)
let foreground = ink.makeImage()!
func drawBackground(_ c: CGContext) {
  let colors = [
    CGColor(srgbRed: 1, green: 1, blue: 1, alpha: 1),
    CGColor(srgbRed: 0.956, green: 0.979, blue: 1, alpha: 1),
  ]
  let g = CGGradient(colorsSpace: color, colors: colors as CFArray, locations: [0, 1])!
  c.drawLinearGradient(g, start: CGPoint(x: 0, y: c.height), end: CGPoint(x: 0, y: 0), options: [])
}
func layer(_ n: Int, kind: String) -> CGContext {
  let c = surface(n)
  let side = CGFloat(n)
  let bounds = square(side)
  switch kind {
  case "background": drawBackground(c)
  case "foreground":
    // The center 72 dp of the 108 dp layer correspond to the visible icon.
    let gap = side * (1 - 0.95 * 72 / 108) * 0.5
    c.draw(foreground, in: bounds.insetBy(dx: gap, dy: gap))
  case "legacy": c.draw(master, in: bounds)
  case "circle", "square", "rounded":
    if kind == "circle" {
      c.addEllipse(in: bounds)
      c.clip()
    }
    if kind == "rounded" {
      c.addPath(
        CGPath(
          roundedRect: bounds, cornerWidth: side * 0.225, cornerHeight: side * 0.225, transform: nil
        ))
      c.clip()
    }
    drawBackground(c)
    c.draw(foreground, in: bounds.insetBy(dx: 0.025 * side, dy: 0.025 * side))
  default: fatalError()
  }
  return c
}
for (density, n) in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)] {
  let folder = output.appendingPathComponent("res/mipmap-" + density)
  for (kind, suffix, side) in [
    ("background", "_background", n * 9 / 4), ("foreground", "_foreground", n * 9 / 4),
    ("legacy", "", n), ("circle", "_round", n),
  ] {
    let url = folder.appendingPathComponent("ic_launcher" + suffix + ".webp")
    try webp(layer(side, kind: kind), url)
  }
}
png(
  layer(512, kind: "square").makeImage()!,
  output.appendingPathComponent("ic_launcher-playstore.png"))
for s in ["circle", "rounded", "square", "foreground"] {
  png(layer(296, kind: s).makeImage()!, URL(fileURLWithPath: s + ".png"))
}
