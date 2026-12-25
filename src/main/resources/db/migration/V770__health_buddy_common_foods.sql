-- Everyday foods missing from the Health Buddy food list.
-- Figures: USDA FoodData Central (SR Legacy), per the serving shown.
INSERT INTO manacommunity.food_catalog
    (name, name_local, category, cuisine, serving_size, serving_unit, calories_per_serving,
     protein_per_serving, carbs_per_serving, fat_per_serving, fiber_per_serving,
     is_vegetarian, is_vegan, region, verified, created_at, updated_at)
SELECT f.name, f.name_local, f.category, 'Indian', '1', f.serving_unit, f.calories,
       f.protein, f.carbs, f.fat, f.fiber, f.vegetarian, f.vegan, 'All India', TRUE, NOW(), NOW()
FROM (VALUES
    ('Rice',       'चावल',      'Main Course', 'cup',   205, 4.25, 44.51, 0.44, 0.63, TRUE,  TRUE),
    ('Boiled Egg', 'उबला अंडा', 'Side Dish',   'piece',  78, 6.29,  0.56, 5.31, 0.00, FALSE, FALSE),
    ('Banana',     'केला',      'Fruit',       'piece', 105, 1.28, 26.95, 0.39, 3.07, TRUE,  TRUE),
    ('Apple',      'सेब',       'Fruit',       'piece',  95, 0.48, 25.13, 0.31, 4.37, TRUE,  TRUE),
    ('Curd',       'दही',       'Side Dish',   'cup',   150, 8.50, 11.41, 7.96, 0.00, TRUE,  FALSE),
    ('Milk',       'दूध',       'Beverage',    'cup',   149, 7.69, 11.71, 7.93, 0.00, TRUE,  FALSE)
) AS f(name, name_local, category, serving_unit, calories, protein, carbs, fat, fiber, vegetarian, vegan)
WHERE NOT EXISTS (SELECT 1 FROM manacommunity.food_catalog c WHERE LOWER(c.name) = LOWER(f.name));
