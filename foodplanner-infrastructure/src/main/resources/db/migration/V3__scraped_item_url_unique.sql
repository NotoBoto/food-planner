-- Eine gescrapte Zeile ist über ihre URL identifiziert (#14): Ein erneuter Scrape derselben Seite frischt die
-- vorhandene Zeile über refreshScrapedFields auf, statt eine zweite einzureihen.
ALTER TABLE scraped_item ADD CONSTRAINT scraped_item_url_unique UNIQUE (url);
