-- 5. CATEGORY REFERENCE ON INCOMES AND EXPENSES
-- Migrate expenses from a free-form category VARCHAR to a category_id FK.
-- Adds category_id FK to incomes too (income previously had no category).

-- Incomes: add nullable category_id FK (nullable — income may be uncategorized)
ALTER TABLE incomes ADD COLUMN category_id BIGINT;
CREATE INDEX idx_incomes_category_id ON incomes (category_id);

-- Expenses: add nullable category_id FK first so we can populate it safely
ALTER TABLE expenses ADD COLUMN category_id BIGINT;
CREATE INDEX idx_expenses_category_id ON expenses (category_id);

-- Populate expense category_id by matching existing category name to the
-- categories table, same user, expense type only.
UPDATE expenses e
SET category_id = c.id
FROM categories c
WHERE e.category = c.name
  AND c.type = 'EXPENSE'
  AND c.user_id = e.user_id;

-- Make expense category_id NOT NULL now that all existing rows are populated
ALTER TABLE expenses ALTER COLUMN category_id SET NOT NULL;

-- Drop the old free-form category column (data already migrated above)
ALTER TABLE expenses DROP COLUMN category;

-- Add FK constraints
ALTER TABLE expenses ADD CONSTRAINT fk_expenses_category
    FOREIGN KEY (category_id) REFERENCES categories (id);

ALTER TABLE incomes ADD CONSTRAINT fk_incomes_category
    FOREIGN KEY (category_id) REFERENCES categories (id);
