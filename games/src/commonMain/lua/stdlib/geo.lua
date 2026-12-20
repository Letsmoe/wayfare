-- Geometry on integer microdegrees, with no floating point, so every device gets the same answer.
--
-- Points are { lat = <microdegrees>, lon = <microdegrees> }. Distances are in whole meters,
-- measured in a local flat projection: one microdegree of latitude is 0.111195 m everywhere, and
-- longitude is scaled by the cosine of the play area's latitude, which the game creator computes
-- once and stores in the parameters as `geo_scale` (cos(latitude) * 65536). Within a city the
-- error is well under one percent, and it is the same on every phone, which matters more.

local geo = {}

-- One degree of latitude is 111195 m, so meters = microdegrees * 111195 // 1000000.
local METERS_PER_DEGREE = 111195
local SCALE_ONE = 65536

local function scale_of(scale)
  return scale or SCALE_ONE
end

-- The east-west and north-south offsets from a to b in meters (signed).
function geo.offset(a, b, scale)
  local dy = (b.lat - a.lat) * METERS_PER_DEGREE // 1000000
  local dx = (b.lon - a.lon) * METERS_PER_DEGREE // 1000000 * scale_of(scale) // SCALE_ONE
  return dx, dy
end

-- Distance between two points in meters.
function geo.distance(a, b, scale)
  local dx, dy = geo.offset(a, b, scale)
  return math.isqrt(dx * dx + dy * dy)
end

-- Whether point p is within `meters` of center.
function geo.within(p, center, meters, scale)
  local dx, dy = geo.offset(center, p, scale)
  return dx * dx + dy * dy <= meters * meters
end

-- Whether p lies inside one ring (a list of points), by ray casting with exact integer arithmetic.
local function in_ring(p, ring)
  local inside = false
  local n = #ring
  local j = n
  for i = 1, n do
    local a, b = ring[i], ring[j]
    if (a.lat > p.lat) ~= (b.lat > p.lat) then
      -- p is left of edge a-b at p's latitude?  Cross-multiplied to avoid division.
      local lhs = (p.lon - a.lon) * (b.lat - a.lat)
      local rhs = (b.lon - a.lon) * (p.lat - a.lat)
      if (b.lat > a.lat and lhs < rhs) or (b.lat < a.lat and lhs > rhs) then inside = not inside end
    end
    j = i
  end
  return inside
end

-- Whether p lies inside an area given as a list of rings. Rings combine by the even-odd rule, so
-- holes and several separate parts need no special treatment.
function geo.inside(p, rings)
  local inside = false
  for _, ring in ipairs(rings) do
    if in_ring(p, ring) then inside = not inside end
  end
  return inside
end

-- The point of `points` nearest to p, its index, and the distance in meters.
function geo.nearest(p, points, scale)
  local best, best_index, best_distance
  for index, point in ipairs(points) do
    local d = geo.distance(p, point, scale)
    if best_distance == nil or d < best_distance then best, best_index, best_distance = point, index, d end
  end
  return best, best_index, best_distance
end

-- The scale stored in the game parameters (see the header).
function geo.scale(params)
  return params.geo_scale or SCALE_ONE
end

-- "850 m" or "2.4 km", without floating point.
function geo.format_distance(meters)
  if meters < 1000 then return meters .. " m" end
  local tenths = (meters + 50) // 100
  if tenths % 10 == 0 or meters >= 10000 then return (tenths // 10) .. " km" end
  return (tenths // 10) .. "." .. (tenths % 10) .. " km"
end

return geo
