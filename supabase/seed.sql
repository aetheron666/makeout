-- ===========================================================================
-- MakeOut :: 0005 : interest catalog seed
-- Idempotent: re-running updates names/order without duplicating rows.
-- The Android client caches this catalog and falls back to the bundled
-- assets/interests.json copy only until the first successful sync.
-- ===========================================================================

insert into public.interest_categories (slug, name, emoji, sort_order) values
    ('food-drinks', 'Food & Drinks', '🍜', 1),
    ('entertainment', 'Entertainment', '🎬', 2),
    ('music', 'Music', '🎧', 3),
    ('sports-fitness', 'Sports & Fitness', '🏃', 4),
    ('travel-outdoors', 'Travel & Outdoors', '🏔', 5),
    ('lifestyle', 'Lifestyle', '🌿', 6),
    ('creative', 'Creative', '🎨', 7),
    ('gaming-tech', 'Gaming & Tech', '🎮', 8)
on conflict (slug) do update set
    name = excluded.name, emoji = excluded.emoji, sort_order = excluded.sort_order;

with catalog(category_slug, slug, name, emoji, is_adult, sort_order) as (
    values
    -- Food & Drinks
    ('food-drinks', 'coffee', 'Coffee', '☕', false, 1),
    ('food-drinks', 'tea', 'Tea', '🍵', false, 2),
    ('food-drinks', 'mocktails', 'Mocktails', '🍹', false, 3),
    ('food-drinks', 'beer', 'Beer', '🍺', true, 4),
    ('food-drinks', 'fast-food', 'Fast Food', '🍟', false, 5),
    ('food-drinks', 'street-food', 'Street Food', '🌮', false, 6),
    ('food-drinks', 'fine-dining', 'Fine Dining', '🍽', false, 7),
    ('food-drinks', 'home-cooking', 'Home Cooking', '🥘', false, 8),
    ('food-drinks', 'vegetarian', 'Vegetarian Food', '🥗', false, 9),
    ('food-drinks', 'desserts', 'Desserts', '🍰', false, 10),
    ('food-drinks', 'pizza', 'Pizza', '🍕', false, 11),
    ('food-drinks', 'italian', 'Italian Food', '🍝', false, 12),
    ('food-drinks', 'japanese', 'Japanese Food', '🍣', false, 13),
    -- Entertainment
    ('entertainment', 'movies', 'Movies', '🎥', false, 1),
    ('entertainment', 'web-series', 'Web Series', '📺', false, 2),
    ('entertainment', 'anime', 'Anime', '🌸', false, 3),
    ('entertainment', 'comedy', 'Comedy', '🎤', false, 4),
    ('entertainment', 'documentaries', 'Documentaries', '🎞', false, 5),
    ('entertainment', 'concerts', 'Concerts', '🎪', false, 6),
    ('entertainment', 'theatre', 'Theatre', '🎭', false, 7),
    -- Music
    ('music', 'pop', 'Pop', '🎵', false, 1),
    ('music', 'hip-hop', 'Hip-Hop', '🎙', false, 2),
    ('music', 'rock', 'Rock', '🎸', false, 3),
    ('music', 'indie', 'Indie', '🪕', false, 4),
    ('music', 'classical', 'Classical', '🎻', false, 5),
    ('music', 'edm', 'EDM', '🎛', false, 6),
    ('music', 'bollywood', 'Bollywood', '💃', false, 7),
    ('music', 'tamil', 'Tamil Music', '🎶', false, 8),
    -- Sports & Fitness
    ('sports-fitness', 'gym', 'Gym', '🏋', false, 1),
    ('sports-fitness', 'cricket', 'Cricket', '🏏', false, 2),
    ('sports-fitness', 'football', 'Football', '⚽', false, 3),
    ('sports-fitness', 'badminton', 'Badminton', '🏸', false, 4),
    ('sports-fitness', 'running', 'Running', '👟', false, 5),
    ('sports-fitness', 'yoga', 'Yoga', '🧘', false, 6),
    ('sports-fitness', 'cycling', 'Cycling', '🚴', false, 7),
    ('sports-fitness', 'swimming', 'Swimming', '🏊', false, 8),
    -- Travel & Outdoors
    ('travel-outdoors', 'road-trips', 'Road Trips', '🚗', false, 1),
    ('travel-outdoors', 'mountains', 'Mountains', '🏔', false, 2),
    ('travel-outdoors', 'beaches', 'Beaches', '🏖', false, 3),
    ('travel-outdoors', 'camping', 'Camping', '🏕', false, 4),
    ('travel-outdoors', 'trekking', 'Trekking', '🥾', false, 5),
    ('travel-outdoors', 'photography', 'Photography', '📷', false, 6),
    ('travel-outdoors', 'solo-travel', 'Solo Travel', '🎒', false, 7),
    -- Lifestyle
    ('lifestyle', 'reading', 'Reading', '📚', false, 1),
    ('lifestyle', 'fashion', 'Fashion', '👗', false, 2),
    ('lifestyle', 'shopping', 'Shopping', '🛍', false, 3),
    ('lifestyle', 'spirituality', 'Spirituality', '🕯', false, 4),
    ('lifestyle', 'pets', 'Pets', '🐾', false, 5),
    ('lifestyle', 'cooking', 'Cooking', '🍳', false, 6),
    ('lifestyle', 'gardening', 'Gardening', '🪴', false, 7),
    -- Creative
    ('creative', 'drawing', 'Drawing', '✏️', false, 1),
    ('creative', 'painting', 'Painting', '🖌', false, 2),
    ('creative', 'writing', 'Writing', '📝', false, 3),
    ('creative', 'designing', 'Designing', '🖍', false, 4),
    ('creative', 'dancing', 'Dancing', '🕺', false, 5),
    ('creative', 'singing', 'Singing', '🎙', false, 6),
    ('creative', 'video-editing', 'Video Editing', '🎬', false, 7),
    -- Gaming & Tech
    ('gaming-tech', 'pc-gaming', 'PC Gaming', '🖥', false, 1),
    ('gaming-tech', 'mobile-gaming', 'Mobile Gaming', '📱', false, 2),
    ('gaming-tech', 'console-gaming', 'Console Gaming', '🕹', false, 3),
    ('gaming-tech', 'technology', 'Technology', '⚙️', false, 4),
    ('gaming-tech', 'programming', 'Programming', '💻', false, 5),
    ('gaming-tech', 'artificial-intelligence', 'Artificial Intelligence', '🤖', false, 6)
)
insert into public.interests (category_id, slug, name, emoji, is_adult, sort_order)
select c.id, catalog.slug, catalog.name, catalog.emoji, catalog.is_adult, catalog.sort_order
from catalog
join public.interest_categories c on c.slug = catalog.category_slug
on conflict (slug) do update set
    name = excluded.name,
    emoji = excluded.emoji,
    is_adult = excluded.is_adult,
    sort_order = excluded.sort_order,
    category_id = excluded.category_id;
